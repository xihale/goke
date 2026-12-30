package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Habit
import app.goke.core.model.HabitCheckIn
import app.goke.core.model.HabitCheckInMode
import app.goke.core.model.HabitCheckInStatus
import app.goke.core.model.HabitScheduleType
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
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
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
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class HabitPrimitivesUiTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val lightSettings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    @Test
    fun habitCheckInSheetExposesRadioSemanticsAnd48dpTargets() {
        val habit =
            Habit(
                id = "h-manual",
                name = "阅读",
                checkInMode = HabitCheckInMode.MANUAL,
                targetAmount = 30,
                unit = "分钟",
            )
        val today = LocalDate.of(2026, 12, 29)
        var savedStatus: HabitCheckInStatus? = null

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                HabitCheckInSheet(
                    habit = habit,
                    date = today,
                    existing = null,
                    onDismiss = {},
                    onSave = { st, _, _ -> savedStatus = st },
                )
            }
        }
        rule.waitForIdle()

        val radioRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        val labels = listOf("已完成", "进行中", "已跳过", "未达成")
        labels.forEach { label ->
            val node = rule.onNodeWithText(label)
            node.assert(radioRole)
            node.assertHeightIsAtLeast(48.dp)
            if (label == "已完成") {
                node.assertIsSelected()
            } else {
                node.assertIsNotSelected()
            }
        }

        rule.onNodeWithText("进行中").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("进行中").assertIsSelected()
        rule.onNodeWithText("已完成").assertIsNotSelected()
        saveShot("habit_checkin_sheet")

        rule.onNodeWithText("保存").performClick()
        rule.waitForIdle()
        assertEquals(HabitCheckInStatus.PARTIAL, savedStatus)
    }

    @Test
    fun habitEditScreenExposesSemanticControlsRemindersAndArchiveSwitch() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val existingHabit =
            Habit(
                id = "h-edit-1",
                name = "早起喝水",
                checkInMode = HabitCheckInMode.COMPLETE_ALL,
                scheduleType = HabitScheduleType.WEEKDAYS,
                weekdays = setOf(1, 3, 5),
                weeklyTargetDays = 4,
                reminderTimes = listOf(LocalTime.of(8, 30), LocalTime.of(21, 0)),
                archived = false,
            )
        runBlocking {
            val snap = app.repo.snapshot.value
            val changes =
                buildList<Change> {
                    snap.habits.forEach { add(Change.Remove(it)) }
                    add(Change.Add(existingHabit))
                }
            app.repo.commit(
                ChangeSet("seed-habit-edit-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
                record = false,
            )
        }

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    HabitEditScreen(id = existingHabit.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        val radioRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        val checkboxRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        val switchRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)

        // Check-in mode SegmentedPill
        listOf("一键完成", "每次累加", "手动填写").forEach { label ->
            val node = rule.onNodeWithText(label).performScrollTo()
            node.assert(radioRole)
            node.assertHeightIsAtLeast(48.dp)
            if (label == "一键完成") node.assertIsSelected() else node.assertIsNotSelected()
        }

        // Schedule type SegmentedPill
        listOf("每天", "按星期", "每周次数").forEach { label ->
            val node = rule.onNodeWithText(label).performScrollTo()
            node.assert(radioRole)
            node.assertHeightIsAtLeast(48.dp)
            if (label == "按星期") node.assertIsSelected() else node.assertIsNotSelected()
        }

        // Weekday 7-day semantic Checkbox row
        val dayLabels = listOf(1 to "一", 2 to "二", 3 to "三", 4 to "四", 5 to "五", 6 to "六", 7 to "日")
        dayLabels.forEach { (dow, label) ->
            val node = rule.onNode(hasText(label) and checkboxRole).performScrollTo()
            node.assertHeightIsAtLeast(48.dp)
            node.assertWidthIsAtLeast(48.dp)
            if (dow in setOf(1, 3, 5)) node.assertIsOn() else node.assertIsOff()
        }
        rule.onNode(hasText("二") and checkboxRole).performClick()
        rule.waitForIdle()
        rule.onNode(hasText("二") and checkboxRole).assertIsOn()
        saveShot("habit_edit_screen")

        // Weekly target count InlineTabStrip
        rule.onNodeWithText("每周次数").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("每周 4 天").performScrollTo().assertIsSelected()
        rule.onNodeWithText("每周 6 天").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("每周 6 天").performScrollTo().assertIsSelected()

        // Grouped reminder rows with 48dp delete IconButton
        rule.onNodeWithText("08:30").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("21:00").performScrollTo().assertIsDisplayed()
        val deleteButtons = rule.onAllNodes(hasContentDescription("删除") and hasClickAction())
        deleteButtons.assertCountEquals(2)
        deleteButtons[0].assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("08:30").assertCountEquals(0)
        rule.onNodeWithText("21:00").assertIsDisplayed()

        // Archive SwitchRow inside ExpressiveGroup
        val archiveNode = rule.onNode(hasText("归档习惯") and switchRole).performScrollTo()
        archiveNode.assertIsOff()
        archiveNode.performClick()
        rule.waitForIdle()
        rule.onNode(hasText("归档习惯") and switchRole).assertIsOn()
    }

    @Test
    fun habitEntryCardExposesCheckboxSemanticsAnd48dpTargets() {
        val today = LocalDate.of(2026, 12, 29)
        val doneHabit = Habit(id = "h-1", name = "背单词", checkInMode = HabitCheckInMode.COMPLETE_ALL)
        val pendingHabit = Habit(id = "h-2", name = "拉伸", checkInMode = HabitCheckInMode.COMPLETE_ALL)
        val snap =
            Snapshot(
                habits = listOf(doneHabit, pendingHabit),
                habitCheckIns =
                    listOf(
                        HabitCheckIn(
                            id = "ci-1",
                            habitId = doneHabit.id,
                            date = today,
                            status = HabitCheckInStatus.COMPLETED,
                            amount = 1,
                        ),
                    ),
            )
        var clickedHabitId: String? = null

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                HabitEntryCard(
                    snap = snap,
                    date = today,
                    onOpenHabits = {},
                    onOpenDetail = {},
                    onQuickCheckIn = { clickedHabitId = it.id },
                )
            }
        }
        rule.waitForIdle()

        val checkboxRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        val doneNode = rule.onNode(hasText("背单词") and checkboxRole)
        doneNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        doneNode.assertHeightIsAtLeast(48.dp)

        val pendingNode = rule.onNode(hasText("拉伸") and checkboxRole)
        pendingNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
        pendingNode.assertHeightIsAtLeast(48.dp)
        pendingNode.performClick()
        rule.waitForIdle()
        assertEquals(pendingHabit.id, clickedHabitId)
    }

    @Test
    fun habitEntryCardToggleSnapsCleanlyUnderReduceMotion() {
        val today = LocalDate.of(2026, 12, 29)
        val habit = Habit(id = "h-rm", name = "拉伸", checkInMode = HabitCheckInMode.COMPLETE_ALL)
        val completedCheckIn =
            HabitCheckIn(
                id = "ci-rm",
                habitId = habit.id,
                date = today,
                status = HabitCheckInStatus.COMPLETED,
                amount = 1,
            )
        var achievedState by mutableStateOf(false)

        rule.mainClock.autoAdvance = false
        rule.setContent {
            val snap =
                Snapshot(
                    habits = listOf(habit),
                    habitCheckIns = if (achievedState) listOf(completedCheckIn) else emptyList(),
                )
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    HabitEntryCard(
                        snap = snap,
                        date = today,
                        onOpenHabits = {},
                        onOpenDetail = {},
                        onQuickCheckIn = { achievedState = !achievedState },
                    )
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()

        val checkboxRole = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox)
        val rowNode = rule.onNode(hasText("拉伸") and checkboxRole)
        rowNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))

        rowNode.performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rowNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
        saveShot("habit_entry_card_checked")

        rowNode.performClick()
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rowNode.assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Off))
    }

    @Test
    fun habitDetailMonthlyDayTileUpdatesOnSaveClearAndSwitchesMonthsCleanly() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val habit =
            Habit(
                id = "h-detail-1",
                name = "晨跑",
                checkInMode = HabitCheckInMode.MANUAL,
            )
        runBlocking {
            val snap = app.repo.snapshot.value
            val changes =
                buildList<Change> {
                    snap.habits.forEach { add(Change.Remove(it)) }
                    snap.habitCheckIns.forEach { add(Change.Remove(it)) }
                    add(Change.Add(habit))
                }
            app.repo.commit(
                ChangeSet("seed-habit-detail-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
                record = false,
            )
        }

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    HabitDetailScreen(id = habit.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // Tap day 1 of the current month, mark it as SKIPPED, and save
        rule.onNodeWithText("1").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("已跳过").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("保存").performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.habitCheckIns.any {
                it.deletedAt == null && it.habitId == habit.id && it.status == HabitCheckInStatus.SKIPPED
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("-").assertIsDisplayed()
        saveShot("habit_detail_tile_skipped")

        // Tap day 1 again and clear the check-in
        rule.onNodeWithText("1").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("清除记录").performClick()
        rule.waitUntil(5_000) {
            app.repo.snapshot.value.habitCheckIns
                .none { it.deletedAt == null && it.habitId == habit.id }
        }
        rule.waitForIdle()
        rule.onAllNodesWithText("-").assertCountEquals(0)

        // Switch months back and forth cleanly
        rule.onNodeWithContentDescription("上个月").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("下个月").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("1").assertIsDisplayed()
    }
}
