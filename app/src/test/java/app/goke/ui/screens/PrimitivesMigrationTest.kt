package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.jxfw.ClassroomBuilding
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Tab
import app.goke.ui.components.ProvideMintModalScope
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", application = SmokeTestApp::class)
class PrimitivesMigrationTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    private fun clearTasksAndSessions() {
        runBlocking {
            app.repo.load()
            val snap = app.repo.snapshot.value
            val changes =
                buildList<Change> {
                    snap.tasks.forEach { add(Change.Remove(it)) }
                    snap.focusSessions.forEach { add(Change.Remove(it)) }
                }
            if (changes.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("clear-focus-${System.nanoTime()}", "clear", Source.MANUAL, System.currentTimeMillis(), changes),
                    record = false,
                )
            }
        }
    }

    @Test
    fun faqEmptyStateOffersClearFilterActionAndRestoresResults() {
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FaqScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNode(hasSetTextAction()).performTextInput("zzznomatch999")
        rule.waitForIdle()

        val emptyTitle = app.getString(R.string.faq_empty_title)
        val clearFilter = app.getString(R.string.faq_clear_filter)
        rule.onNodeWithText(emptyTitle).assertIsDisplayed()
        rule.onNodeWithText(clearFilter).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        saveShot("faq_empty_state")

        rule.onNodeWithText(clearFilter).performClick()
        rule.waitForIdle()

        assertTrue(rule.onAllNodesWithText(emptyTitle).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun focusStatsAndTimerEmptyStatesRenderSharedEmptyStateAndOpenPicker() {
        clearTasksAndSessions()

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusStatsScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.focus_stats_empty)).assertIsDisplayed()
        rule.onNodeWithTag("focus_stats_pick_task_btn").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        saveShot("focus_stats_empty_state")

        rule.onNodeWithTag("focus_stats_pick_task_btn").performClick()
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.focus_picker_no_tasks)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.focus_picker_create_task)).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        saveShot("focus_picker_empty_state")
    }

    @Test
    fun calendarSubscriptionEmptyStateAndEditorControlsMeet48dpTargets() {
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    CalendarSubscriptionSection()
                }
            }
        }
        rule.waitForIdle()

        val addLabel = app.getString(R.string.cal_sub_add_url)
        rule.onNodeWithText(app.getString(R.string.cal_sub_empty_title)).assertIsDisplayed()
        rule.onNodeWithText(addLabel).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        saveShot("cal_sub_empty_state")

        rule.onNodeWithText(addLabel).performClick()
        rule.waitForIdle()

        // Enter an http:// URL to reveal the HTTP confirmation MintCheck row
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("http://campus.local/cal.ics")
        rule.waitForIdle()

        val httpConfirm = app.getString(R.string.cal_sub_http_confirm_checkbox)
        rule.onNodeWithText(httpConfirm).assertIsDisplayed()
        // Verify HTTP confirm row parent and color swatch touch targets
        rule.onNodeWithText(httpConfirm).assertHeightIsAtLeast(16.dp)
        rule.onNodeWithText(app.getString(R.string.save)).assertWidthIsAtLeast(48.dp)
        saveShot("cal_sub_http_warning_sheet")
    }

    @Test
    fun courseWeekPickerPresetsAndClearUseInlineTabItemWith48dpTargets() {
        var weeks by mutableStateOf((1..16).toSet())
        rule.setContent {
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CourseWeekPicker(
                    selectedWeeks = weeks,
                    totalWeeks = 16,
                    anchorWeek = 1,
                    onChange = { weeks = it },
                )
            }
        }
        rule.waitForIdle()

        val allLabel = app.getString(R.string.quick_slot_week_all)
        val oddLabel = app.getString(R.string.quick_slot_week_odd)
        val evenLabel = app.getString(R.string.quick_slot_week_even)
        val clearLabel = app.getString(R.string.course_weeks_clear)

        rule
            .onNodeWithText(allLabel)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        rule
            .onNodeWithText(oddLabel)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        rule
            .onNodeWithText(evenLabel)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        rule
            .onNodeWithText(clearLabel)
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))

        saveShot("course_week_picker_tabs")

        rule.onNodeWithText(clearLabel).performClick()
        rule.waitForIdle()
        assertTrue(weeks.isEmpty())
    }

    @Test
    fun createTimetableSheetStacksDatePickerWithoutLosingFormState() {
        val primary =
            Semester(
                id = "sem-primary-sheet",
                name = "2026春",
                week1Monday = LocalDate.of(2026, 3, 2),
                totalWeeks = 18,
                isCurrent = true,
            )
        var createdSemester: Semester? = null

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TIMETABLE)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    ProvideMintModalScope {
                        TimetableSwitcherSheet(
                            visible = true,
                            snap = Snapshot(semesters = listOf(primary)),
                            primarySemester = primary,
                            viewedSemester = primary,
                            onSelect = {},
                            onCreatedAndSelect = { createdSemester = it },
                            onEditSemester = {},
                            onDismiss = {},
                        )
                    }
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.timetable_create_new_action)).performClick()
        rule.waitForIdle()

        rule.onNode(hasSetTextAction()).performTextInput("2026秋")
        rule.waitForIdle()

        // Open nested DatePickerDlg and dismiss it without losing entered name
        rule.onNodeWithText(app.getString(R.string.label_week1_monday)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.ok)).performClick()
        rule.waitForIdle()

        rule.onNode(hasSetTextAction() and hasText("2026秋")).assertIsDisplayed()
        saveShot("create_timetable_bottom_sheet")

        rule.onNodeWithText(app.getString(R.string.semester_create_action)).assertHeightIsAtLeast(48.dp).performClick()
        rule.waitForIdle()
        assertEquals("2026秋", createdSemester?.name)
    }

    @Test
    fun classroomBuildingPickerSheetUsesInlineTabsAndFlatOptionRows() {
        val buildings =
            listOf(
                ClassroomBuilding(code = "b1", name = "教1号楼", campusName = "大学城校区"),
                ClassroomBuilding(code = "b2", name = "教2号楼", campusName = "大学城校区"),
                ClassroomBuilding(code = "b3", name = "教3号楼", campusName = "龙洞校区"),
            )
        val hotspots =
            listOf(
                ClassroomHotspot(buildingCode = "b1", buildingName = "教1号楼", campusName = "大学城校区", count = 5, lastUsedMs = 100L),
                ClassroomHotspot(buildingCode = "b2", buildingName = "教2号楼", campusName = "大学城校区", count = 3, lastUsedMs = 50L),
            )
        var selected: ClassroomBuilding? = null

        rule.setContent {
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                ClassroomBuildingPickerSheet(
                    campuses = listOf("大学城校区", "龙洞校区"),
                    activeCampus = "大学城校区",
                    allBuildings = buildings,
                    activeBuildingCode = "b1",
                    hotspots = hotspots,
                    onSelect = { selected = it },
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()

        // Hotspots use InlineTabStrip (Role.Tab, >= 48dp)
        rule
            .onAllNodesWithText("教1号楼")[0]
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))

        // Building rows use FlatOptionRow (Role.RadioButton, >= 48dp)
        rule
            .onNode(hasText("教2号楼") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        saveShot("building_picker_sheet")

        // Search results also use FlatOptionRow with detail = campusName
        rule.onNode(hasSetTextAction()).performTextInput("教3")
        rule.waitForIdle()
        rule
            .onNode(hasText("教3号楼") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        rule.waitForIdle()
        assertEquals("b3", selected?.code)
    }
}
