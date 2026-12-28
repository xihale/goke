package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.Event
import app.goke.core.model.EventKind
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
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class CountdownsScreenTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    private fun seedEvents(events: List<Event>) {
        // Prevent GokeApp.onCreate()'s one-time Unify migration from racing and converting seeded
        // COUNTDOWN/EXAM Event records into Tasks.
        app.settings.update { it.copy(unifiedTasks = true) }
        runBlocking {
            app.repo.load()
            val snap = app.repo.snapshot.value
            val changes =
                buildList<Change> {
                    snap.events.forEach { add(Change.Remove(it)) }
                    events.forEach { add(Change.Add(it)) }
                }
            if (changes.isNotEmpty()) {
                app.repo.commit(
                    ChangeSet("seed-countdowns-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
                    record = false,
                )
            }
        }
    }

    private fun makeCountdown(
        id: String,
        title: String,
        daysOffset: Long,
        kind: EventKind = EventKind.COUNTDOWN,
        important: Boolean = false,
        category: String = "",
        note: String = "",
    ): Event {
        val date = LocalDate.now().plusDays(daysOffset)
        return Event(
            id = id,
            title = title,
            start = date.atStartOfDay(),
            end = date.atTime(LocalTime.of(23, 59)),
            allDay = true,
            category = category,
            colorIndex = 2,
            note = note,
            kind = kind,
            source = Source.MANUAL,
            important = important,
        )
    }

    @Test
    fun deleteCountdownRequiresConfirmDialogSetsUndoPromptAndRestoresOnUndo() {
        val countdown = makeCountdown(id = "cd-1", title = "考研初试", daysOffset = 42, category = "考试")
        seedEvents(listOf(countdown))

        lateinit var capturedActions: Actions
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            capturedActions = actions
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    CountdownsScreen(onBack = {})
                }
            }
        }
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithTag("countdown_card_cd-1").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        // Open edit sheet by tapping card
        rule.onNodeWithTag("countdown_card_cd-1").performClick()
        rule.waitForIdle()
        saveShot("countdowns_edit_sheet")

        // Tap Delete -> ConfirmDialog appears, record is NOT deleted yet
        val deleteLabel = app.getString(R.string.delete)
        val confirmTitle = app.getString(R.string.countdowns_delete_confirm_title)
        rule.onNodeWithText(deleteLabel).performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithText(confirmTitle).assertIsDisplayed()
        assertTrue(
            "Record should remain until confirmation",
            app.repo.snapshot.value.events
                .any { it.id == "cd-1" && it.deletedAt == null },
        )
        saveShot("countdowns_delete_confirm")

        // Confirm deletion in dialog (second node with "删除" text is the dialog confirm button)
        val deleteNodes = rule.onAllNodesWithText(deleteLabel)
        deleteNodes[deleteNodes.fetchSemanticsNodes().lastIndex].performClick()
        rule.waitForIdle()

        // Record is removed and UndoPrompt is populated
        rule.waitUntil(timeoutMillis = 3_000) {
            app.repo.snapshot.value.events
                .none { it.id == "cd-1" && it.deletedAt == null } &&
                capturedActions.undo != null
        }
        val undoPrompt = capturedActions.undo
        assertNotNull("Expected UndoPrompt after deleting countdown", undoPrompt)
        assertEquals(app.getString(R.string.countdowns_deleted_toast), undoPrompt!!.text)

        // Undo restores the exact record
        capturedActions.undoNow()
        rule.waitUntil(timeoutMillis = 3_000) {
            app.repo.snapshot.value.events
                .any { it.id == "cd-1" && it.deletedAt == null }
        }
        assertTrue(
            "Expected countdown to be restored after undo",
            app.repo.snapshot.value.events
                .any { it.id == "cd-1" && it.deletedAt == null },
        )
    }

    @Test
    fun deleteExamRequiresConfirmDialogAndRestoresOnUndo() {
        val exam = makeCountdown(id = "exam-1", title = "高等数学期末考试", daysOffset = 14, kind = EventKind.EXAM, category = "考试")
        seedEvents(listOf(exam))

        lateinit var capturedActions: Actions
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            capturedActions = actions
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    CountdownsScreen(onBack = {})
                }
            }
        }
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithTag("countdown_card_exam-1").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        rule.onNodeWithTag("countdown_card_exam-1").performClick()
        rule.waitForIdle()

        val deleteLabel = app.getString(R.string.delete)
        rule.onNodeWithText(deleteLabel).performScrollTo().performClick()
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.countdowns_delete_confirm_title)).assertIsDisplayed()
        assertTrue(
            "Exam should remain until confirmed",
            app.repo.snapshot.value.events
                .any { it.id == "exam-1" && it.deletedAt == null },
        )

        val deleteNodes = rule.onAllNodesWithText(deleteLabel)
        deleteNodes[deleteNodes.fetchSemanticsNodes().lastIndex].performClick()
        rule.waitForIdle()

        rule.waitUntil(timeoutMillis = 3_000) {
            app.repo.snapshot.value.events
                .none { it.id == "exam-1" && it.deletedAt == null } &&
                capturedActions.undo != null
        }
        assertNotNull("Expected UndoPrompt after deleting exam", capturedActions.undo)

        capturedActions.undoNow()
        rule.waitUntil(timeoutMillis = 3_000) {
            app.repo.snapshot.value.events
                .any { it.id == "exam-1" && it.deletedAt == null && it.kind == EventKind.EXAM }
        }
        assertTrue(
            app.repo.snapshot.value.events
                .any { it.id == "exam-1" && it.deletedAt == null && it.kind == EventKind.EXAM },
        )
    }

    @Test
    fun touchTargetsAndTwoDpCardSpacingMeetDesignStandards() {
        val pinned1 = makeCountdown(id = "p-1", title = "英语六级", daysOffset = 10, important = true, category = "考试", note = "目标 550+")
        val up1 = makeCountdown(id = "u-1", title = "毕业答辩", daysOffset = 20, category = "学业")
        val up2 = makeCountdown(id = "u-2", title = "暑假返乡", daysOffset = 30, category = "生活")
        val done1 = makeCountdown(id = "d-1", title = "期中测验", daysOffset = -5, category = "考试")
        seedEvents(listOf(pinned1, up1, up2, done1))

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    CountdownsScreen(onBack = {})
                }
            }
        }
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithTag("countdown_pin_p-1").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        saveShot("countdowns_screen_light")

        // Pin IconButton must be >= 48dp x 48dp
        rule
            .onNodeWithTag("countdown_pin_p-1")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        // Completed section header must be >= 48dp tall and wide
        rule
            .onNodeWithTag("countdown_completed_header")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        // Adjacent CountdownCard items in the same section must be spaced 2dp apart
        val firstBounds = rule.onNodeWithTag("countdown_card_u-1").getBoundsInRoot()
        val secondBounds = rule.onNodeWithTag("countdown_card_u-2").getBoundsInRoot()
        val gapDp = (secondBounds.top - firstBounds.bottom).value
        assertTrue("Expected ~2dp gap between grouped cards, got ${gapDp}dp", abs(gapDp - 2f) <= 1f)
    }

    @Test
    fun createSheetSupportsOpenCreateOnStartInlineTabStripDeselectionAndNonUndoableSave() {
        seedEvents(emptyList())

        lateinit var capturedActions: Actions
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            capturedActions = actions
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    CountdownsScreen(onBack = {}, openCreateOnStart = true)
                }
            }
        }
        rule.waitForIdle()

        // Sheet opens automatically when openCreateOnStart = true
        val titleFieldLabel = app.getString(R.string.countdowns_field_title)
        rule.onNode(hasSetTextAction() and hasContentDescription(titleFieldLabel)).performTextInput("算法竞赛")

        // Select category preset via InlineTabStrip, then tap again to clear, then select again
        val studyPreset = app.getString(R.string.countdowns_category_preset_study)
        val studyTabMatcher =
            androidx.compose.ui.test
                .hasText(studyPreset) and !hasSetTextAction()
        rule.onNode(studyTabMatcher).performScrollTo().performClick()
        rule.waitForIdle()
        // Category TonalField now displays the selected preset (2 nodes have studyPreset text)
        assertEquals(2, rule.onAllNodesWithText(studyPreset).fetchSemanticsNodes().size)
        // Tapping active preset clears category (back to 1 node with studyPreset text)
        rule.onNode(studyTabMatcher).performClick()
        rule.waitForIdle()
        assertEquals(1, rule.onAllNodesWithText(studyPreset).fetchSemanticsNodes().size)
        // Select again to verify persisted category
        rule.onNode(studyTabMatcher).performClick()
        rule.waitForIdle()

        // Cancel TextButton meets 48dp touch target
        rule
            .onNodeWithText(app.getString(R.string.cancel))
            .performScrollTo()
            .assertHeightIsAtLeast(48.dp)

        // Save commits with undoable = false (does not set UndoPrompt)
        rule.onNodeWithText(app.getString(R.string.save)).performScrollTo().performClick()
        rule.waitUntil(timeoutMillis = 3_000) {
            app.repo.snapshot.value.events
                .any { it.title == "算法竞赛" && it.deletedAt == null }
        }

        val saved =
            app.repo.snapshot.value.events
                .firstOrNull { it.title == "算法竞赛" && it.deletedAt == null }
        assertNotNull("Expected saved countdown in snapshot", saved)
        assertEquals(studyPreset, saved!!.category)
        assertNull("Save should commit with undoable = false", capturedActions.undo)
    }

    @Test
    fun transitionsPinGroupingCompletedAccordionAndEmptySwapWorkCleanly() {
        val up1 = makeCountdown(id = "u-1", title = "毕业答辩", daysOffset = 20, category = "学业")
        val up2 = makeCountdown(id = "u-2", title = "暑假返乡", daysOffset = 30, category = "生活")
        val done1 = makeCountdown(id = "d-1", title = "期中测验", daysOffset = -5, category = "考试")
        seedEvents(listOf(up1, up2, done1))

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides true,
                ) {
                    CountdownsScreen(onBack = {})
                }
            }
        }
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithTag("countdown_card_u-1").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        // Completed cards are collapsed initially, then expand cleanly on header tap and omit pin star button
        assertTrue(rule.onAllNodesWithTag("countdown_card_d-1").fetchSemanticsNodes().isEmpty())
        rule.onNodeWithTag("countdown_completed_header").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("countdown_card_d-1").assertIsDisplayed()
        assertTrue(
            "Completed cards must omit pin star button",
            rule.onAllNodesWithTag("countdown_pin_d-1").fetchSemanticsNodes().isEmpty(),
        )
        saveShot("countdowns_completed_expanded")

        // Pinning u-1 moves it to pinned section with stable key and shows pinned badge
        rule.onNodeWithTag("countdown_pin_u-1").performClick()
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithText(app.getString(R.string.countdowns_pinned_badge)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        rule.onNodeWithTag("countdown_card_u-1").assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.countdowns_pinned_badge)).assertIsDisplayed()

        // Toggling category grouping keeps remaining card displayed with stable key
        rule.onNodeWithText(app.getString(R.string.countdowns_group_by_category)).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("countdown_card_u-2").assertIsDisplayed()

        // Switching to Exam filter swaps to Exam-specific EmptyState, and its action switches back to All
        rule.onAllNodesWithText(app.getString(R.string.countdowns_filter_exam))[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.countdowns_exam_empty_title)).assertIsDisplayed()
        saveShot("countdowns_exam_empty")

        rule.onNodeWithText(app.getString(R.string.countdowns_exam_empty_action)).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("countdown_card_u-1").assertIsDisplayed()
    }

    @Test
    fun creatingCountdownFromTopBarUnderExamFilterResetsFilterToAllAndShowsNewItem() {
        val up1 = makeCountdown(id = "u-1", title = "毕业答辩", daysOffset = 20, category = "学业")
        val done1 = makeCountdown(id = "d-1", title = "期中测验", daysOffset = -5, category = "考试")
        seedEvents(listOf(up1, done1))

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.ME)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalReduceMotion provides true,
                ) {
                    CountdownsScreen(onBack = {})
                }
            }
        }
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithTag("countdown_card_u-1").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()

        // Switch to EXAM filter (empty)
        rule.onAllNodesWithText(app.getString(R.string.countdowns_filter_exam))[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(app.getString(R.string.countdowns_exam_empty_title)).assertIsDisplayed()

        // Open create sheet via top-bar add button while under EXAM filter
        rule.onNode(hasContentDescription(app.getString(R.string.countdowns_add_action))).performClick()
        rule.waitForIdle()

        val titleFieldLabel = app.getString(R.string.countdowns_field_title)
        rule.onNode(hasSetTextAction() and hasContentDescription(titleFieldLabel)).performTextInput("四六级模拟")
        rule.onNodeWithText(app.getString(R.string.save)).performScrollTo().performClick()

        // Filter resets to ALL so the newly created custom countdown is immediately visible
        rule.waitUntil(timeoutMillis = 3_000) {
            rule.onAllNodesWithText("四六级模拟").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        rule.onNodeWithText("四六级模拟").assertIsDisplayed()
        rule.onNodeWithTag("countdown_card_u-1").assertIsDisplayed()
    }
}
