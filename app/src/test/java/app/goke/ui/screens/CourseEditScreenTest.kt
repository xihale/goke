package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Course
import app.goke.core.model.Source
import app.goke.core.time.WeekSets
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
import app.goke.ui.weekdayShort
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
class CourseEditScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun seedSemester(
        app: GokeApp,
        courses: List<Course> = emptyList(),
    ): String =
        runBlocking {
            app.repo.load()
            app.repo.ensureDefaultSemester()
            val sem = app.repo.snapshot.value.currentSemester!!
            if (courses.isNotEmpty()) {
                val ts = System.currentTimeMillis()
                app.repo.commit(
                    ChangeSet(
                        "seed-course-edit-$ts",
                        "seed",
                        Source.MANUAL,
                        ts,
                        courses.map { Change.Add(it.copy(semesterId = sem.id)) },
                    ),
                )
            }
            sem.id
        }

    private fun mountCourseEdit(
        app: GokeApp,
        id: String? = null,
        initialDow: Int? = 2,
        initialPeriod: Int? = 3,
        initialEndPeriod: Int? = 4,
        onBack: () -> Unit = {},
    ) {
        val lightSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )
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
                    CourseEditScreen(
                        id = id,
                        initialDow = initialDow,
                        initialPeriod = initialPeriod,
                        initialEndPeriod = initialEndPeriod,
                        onBack = onBack,
                    )
                }
            }
        }
    }

    @Test
    fun createModeShowsInlineSingleSlotEditorAndSavesWithSingleTeacher() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        seedSemester(app)
        var backCalled = false

        mountCourseEdit(app, id = null, onBack = { backCalled = true })
        rule.waitForIdle()

        val confirmLabel = app.getString(R.string.confirm)
        val nameLabel = app.getString(R.string.course_name_placeholder)
        val roomLabel = app.getString(R.string.label_room)
        val teacherLabel = app.getString(R.string.label_teacher)
        val weekdayLabel = app.getString(R.string.weekday_label)
        val periodsLabel = app.getString(R.string.field_periods)
        val weekLabel = app.getString(R.string.week_label)

        // Confirm disabled while course name is blank
        rule.onNodeWithText(confirmLabel).assertIsDisplayed().assertIsNotEnabled()

        // Inline single-slot controls are visible directly without opening SlotEditorSheet
        rule.onNodeWithText(weekdayLabel).assertIsDisplayed()
        rule.onNodeWithText(periodsLabel).assertIsDisplayed()
        rule.onNodeWithContentDescription(roomLabel).assertIsDisplayed()
        rule.onNodeWithText(weekLabel).performScrollTo().assertIsDisplayed()

        // Only one teacher field exists in single-slot mode
        rule.onAllNodesWithContentDescription(teacherLabel).assertCountEquals(1)

        // Fill course name, room, weekday, and teacher inline
        rule.onNodeWithContentDescription(nameLabel).performScrollTo().performTextInput("数据结构")
        rule.onNodeWithContentDescription(roomLabel).performScrollTo().performTextInput("教3-201")
        rule.onNodeWithContentDescription(teacherLabel).performScrollTo().performTextInput("王老师")
        rule.waitForIdle()

        saveShot("course_edit_create_inline")

        // Save with a single tap on confirm
        rule.onNodeWithText(confirmLabel).assertIsEnabled().performClick()
        rule.waitForIdle()

        assertTrue(backCalled)
        // Actions.commit 异步落库，等待快照反映保存结果后再断言，避免时序抖动
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.courses
                .any { it.deletedAt == null && it.name == "数据结构" }
        }
        val saved =
            app.repo.snapshot.value.courses
                .firstOrNull { it.deletedAt == null && it.name == "数据结构" }
        assertTrue(saved != null)
        assertEquals("教3-201", saved!!.room)
        assertEquals("王老师", saved.teacher)
        assertEquals(2, saved.dayOfWeek)
        assertEquals(3, saved.startPeriod)
        assertEquals(4, saved.endPeriod)
    }

    @Test
    fun editModeShowsConfirmAndPromptsDiscardOnDirtyBack() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val existingId = Ids.next()
        val existing =
            Course(
                id = existingId,
                semesterId = "placeholder",
                name = "操作系统",
                teacher = "李老师",
                room = "教1-101",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                colorIndex = 1,
                source = Source.MANUAL,
            )
        seedSemester(app, listOf(existing))
        var backCalled = false

        mountCourseEdit(app, id = existingId, onBack = { backCalled = true })
        rule.waitForIdle()

        val confirmLabel = app.getString(R.string.confirm)
        val moreLabel = app.getString(R.string.more_options)
        val backLabel = app.getString(R.string.back)
        val roomLabel = app.getString(R.string.label_room)
        val discardTitle = app.getString(R.string.detail_editor_discard_title)
        val discardAction = app.getString(R.string.detail_editor_discard)

        // Edit mode shows confirm (disabled until dirty) alongside overflow delete menu
        rule.onNodeWithText(confirmLabel).assertIsDisplayed().assertIsNotEnabled()
        rule.onNodeWithContentDescription(moreLabel).assertIsDisplayed()

        // Edit room inline -> dirty becomes true -> confirm becomes enabled
        rule.onNodeWithContentDescription(roomLabel).performScrollTo().performTextReplacement("教2-305")
        rule.waitForIdle()
        rule.onNodeWithText(confirmLabel).assertIsEnabled()

        saveShot("course_edit_edit_inline_dirty")

        // Back button prompts discard dialog instead of silently persisting
        rule.onNodeWithContentDescription(backLabel).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(discardTitle).assertIsDisplayed()
        assertFalse(backCalled)

        // Confirm discard -> leaves without saving modified room
        rule.onNodeWithText(discardAction).performClick()
        rule.waitForIdle()
        assertTrue(backCalled)
        val stored =
            app.repo.snapshot.value.courses
                .first { it.id == existingId }
        assertEquals("教1-101", stored.room)
    }

    @Test
    fun addingSecondSlotSwitchesToMultiSlotRowsAndDeletingRestoresInlineEditor() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val existingId = Ids.next()
        val existing =
            Course(
                id = existingId,
                semesterId = "placeholder",
                name = "编译原理",
                teacher = "张老师",
                room = "教4-102",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                colorIndex = 2,
                source = Source.MANUAL,
            )
        seedSemester(app, listOf(existing))

        mountCourseEdit(app, id = existingId)
        rule.waitForIdle()

        val addSlotLabel = app.getString(R.string.course_add_slot)
        val okLabel = app.getString(R.string.ok)
        val teacherLabel = app.getString(R.string.label_teacher)
        val roomLabel = app.getString(R.string.label_room)
        val deleteSlotLabel = app.getString(R.string.course_slot_delete)
        val twoSlotsBadge = app.getString(R.string.courses_slots_count, 2)

        // Add a second slot via course_add_slot -> SlotEditorSheet hides duplicate teacher while slots.size == 1
        rule.onNodeWithText(addSlotLabel).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription(teacherLabel).assertCountEquals(1)
        rule.onAllNodesWithText(app.weekdayShort(3)).onLast().performClick()
        rule
            .onAllNodesWithText(okLabel)
            .onLast()
            .performScrollTo()
            .performClick()
        rule.waitForIdle()

        // Now in multi-slot mode (2 slots): SlotRow items shown, inline room field hidden
        rule.onNodeWithText(twoSlotsBadge).performScrollTo().assertIsDisplayed()
        rule.onAllNodesWithContentDescription(roomLabel).assertCountEquals(0)

        saveShot("course_edit_multi_slot")

        // Tap second slot row (Wed) -> SlotEditorSheet now shows per-slot teacher field (1 on page + 1 in sheet = 2)
        val secondSlotText = app.getString(R.string.course_line, app.weekdayShort(3), 1, 2, WeekSets.format((1..16).toSet()))
        rule.onNodeWithText(secondSlotText).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription(teacherLabel).assertCountEquals(2)

        // Delete second slot -> returns to slots.size == 1 -> inline editor restored with first slot intact
        rule.onNodeWithText(deleteSlotLabel).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onAllNodesWithContentDescription(roomLabel).assertCountEquals(1)
        rule.onNodeWithText("教4-102").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `custom color picker saves opaque ARGB and tapping preset clears customColor`() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val existingId = Ids.next()
        val existing =
            Course(
                id = existingId,
                semesterId = "",
                name = "编译原理",
                teacher = "赵老师",
                room = "教1-305",
                dayOfWeek = 2,
                startPeriod = 3,
                endPeriod = 4,
                weeks = (1..16).toSet(),
                colorIndex = 1,
                source = Source.MANUAL,
            )
        seedSemester(app, listOf(existing))
        var backCalled = false
        val mountKey = androidx.compose.runtime.mutableIntStateOf(0)

        val lightSettings =
            Settings(
                themeSource = ThemeSource.CUSTOM,
                seedColor = 0xFF2B6CB0.toInt(),
                darkMode = DarkMode.LIGHT,
            )
        rule.setContent {
            androidx.compose.runtime.key(mountKey.intValue) {
                val nav = rememberNav()
                val scope = rememberCoroutineScope()
                val actions = remember { Actions(app, scope, nav) }
                GokeTheme(settings = lightSettings) {
                    CompositionLocalProvider(
                        LocalApp provides app,
                        LocalActions provides actions,
                        LocalNav provides nav,
                    ) {
                        CourseEditScreen(
                            id = existingId,
                            initialDow = 2,
                            initialPeriod = 3,
                            initialEndPeriod = 4,
                            onBack = { backCalled = true },
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        val customDesc = app.getString(R.string.course_custom_color)
        val hexLabel = app.getString(R.string.theme_hex)
        val okLabel = app.getString(R.string.ok)
        val preset3Desc = app.getString(R.string.color_n, 3)

        // Open custom color dialog
        rule.onNodeWithContentDescription(customDesc).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(customDesc).assertIsDisplayed()

        // Enter custom hex color #E55353
        rule.onNodeWithContentDescription(hexLabel).performScrollTo().performTextReplacement("#E55353")
        rule.waitForIdle()

        // Capture dialog screenshot to /tmp for PR verification
        val dialogBmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File("/tmp/course_custom_color_dialog.png").outputStream().use { dialogBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        // Confirm custom color in dialog
        rule.onAllNodesWithText(okLabel).onLast().performClick()
        rule.waitForIdle()

        // Capture course edit screen with custom color selected
        val editorBmp = rule.onRoot().captureToImage().asAndroidBitmap()
        File("/tmp/course_edit_custom_color_selected.png").outputStream().use { editorBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }

        // Save -> persists opaque customColor 0xFFE55353 while preserving colorIndex
        rule.onNodeWithText(okLabel).assertIsEnabled().performClick()
        rule.waitUntil(5_000) {
            backCalled &&
                app.repo.snapshot.value.courses
                    .singleOrNull { it.deletedAt == null && it.id == existingId }
                    ?.customColor == 0xFFE55353.toInt()
        }
        val saved =
            app.repo.snapshot.value.courses
                .single { it.deletedAt == null && it.id == existingId }
        assertEquals(0xFFE55353.toInt(), saved.customColor)
        assertEquals(1, saved.colorIndex)

        // Remount and tap preset 3 -> clears customColor to null and sets colorIndex = 2
        backCalled = false
        mountKey.intValue++
        rule.waitForIdle()
        rule.onNodeWithContentDescription(preset3Desc).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(okLabel).assertIsEnabled().performClick()
        rule.waitUntil(5_000) {
            backCalled &&
                app.repo.snapshot.value.courses
                    .singleOrNull { it.deletedAt == null && it.id == existingId }
                    ?.customColor == null
        }
        val cleared =
            app.repo.snapshot.value.courses
                .single { it.deletedAt == null && it.id == existingId }
        assertEquals(null, cleared.customColor)
        assertEquals(2, cleared.colorIndex)
    }
}
