package app.goke.ui.screens

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Change
import app.goke.core.change.ChangeSet
import app.goke.core.model.FocusMode
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.data.DarkMode
import app.goke.data.FaqCatalog
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Tab
import app.goke.ui.components.SegmentedPill
import app.goke.ui.rememberNav
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi", application = SmokeTestApp::class)
class FilterChipMigrationTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    @After
    fun tearDown() {
        app.focusTimer.cancelActive()
        app.focusTimer.dismissBanner()
    }

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val tmpFile = File("/tmp/$name.png")
        tmpFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", tmpFile.exists() && tmpFile.length() > 5_000L)
    }

    private fun seedTask(task: Task) {
        runBlocking {
            app.repo.load()
            val snap = app.repo.snapshot.value
            val changes =
                buildList<Change> {
                    snap.tasks.forEach { add(Change.Remove(it)) }
                    snap.focusSessions.forEach { add(Change.Remove(it)) }
                    add(Change.Add(task))
                }
            app.repo.commit(
                ChangeSet("seed-mig-${System.nanoTime()}", "seed", Source.MANUAL, System.currentTimeMillis(), changes),
                record = false,
            )
        }
    }

    @Test
    fun segmentedPillRespectsEnabledParameter() {
        var selected by mutableStateOf("a")
        var enabled by mutableStateOf(true)
        var callbackCount = 0

        rule.setContent {
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                SegmentedPill(
                    options = listOf("a" to "Option A", "b" to "Option B"),
                    selected = selected,
                    onSelect = {
                        callbackCount++
                        selected = it
                    },
                    enabled = enabled,
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("Option A").assertIsEnabled().assertIsSelected()
        rule.onNodeWithText("Option B").assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals("b", selected)
        assertEquals(1, callbackCount)

        enabled = false
        rule.waitForIdle()
        rule.onNodeWithText("Option A").assertIsNotEnabled()
        rule.onNodeWithText("Option B").assertIsNotEnabled()
        rule.onNodeWithText("Option A").performClick()
        rule.waitForIdle()
        assertEquals("b", selected)
        assertEquals(1, callbackCount)
    }

    @Test
    fun faqScreenUsesInlineTabStripAndFiltersCategories() {
        val bundle = FaqCatalog.load(app)
        assertTrue("Expected non-empty FAQ categories", bundle.categories.isNotEmpty())
        val firstCategory = bundle.categories.first()
        val allLabel = app.getString(R.string.faq_category_all)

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

        rule.onNodeWithText(allLabel).assertIsDisplayed().assertIsSelected()
        rule.onNodeWithText(firstCategory.title).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(firstCategory.title).assertIsSelected()
        saveShot("faq_inline_tab_strip")

        rule.onNodeWithText(allLabel).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(allLabel).assertIsSelected()
    }

    @Test
    fun focusTimerScreenUpdatesPresetsWhenIdleAndLocksModeWhenActive() {
        val task = Task(id = "t-pill-test", title = "高等数学复习")
        seedTask(task)

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = Settings(themeSource = ThemeSource.DYNAMIC, darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    FocusTimerScreen(taskId = task.id, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        // Default Pomodoro work duration is 25:00; switch to 45 minutes preset
        rule.onNodeWithText("25:00").assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.focus_minutes_short, 45)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("45:00").assertIsDisplayed()

        // Select 10 minutes break preset
        val break10 = app.getString(R.string.focus_minutes_short, 10)
        rule.onNodeWithText(break10).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(break10).assertIsSelected()
        saveShot("focus_timer_idle_segmented_pills")

        // Start timer -> mode SegmentedPill locks while active
        rule.runOnIdle {
            app.focusTimer.start(
                taskId = task.id,
                taskTitle = task.title,
                courseId = null,
                courseName = null,
                mode = FocusMode.POMODORO,
                workMinutes = 45,
                breakMinutes = 10,
            )
        }
        rule.waitForIdle()

        val pomodoroLabel = app.getString(R.string.focus_mode_pomodoro)
        val stopwatchLabel = app.getString(R.string.focus_mode_stopwatch)
        rule.onAllNodesWithText(pomodoroLabel).onFirst().assertIsNotEnabled()
        rule.onNodeWithText(stopwatchLabel).assertIsNotEnabled().performClick()
        rule.waitForIdle()
        assertEquals(
            FocusMode.POMODORO,
            app.focusTimer.state.value.active
                ?.mode,
        )
        saveShot("focus_timer_active_disabled_mode")
    }

    @Test
    fun calendarSubscriptionEditorRendersRefreshIntervalsInSegmentedPillAt360dp() {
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

        rule.onNodeWithText(app.getString(R.string.cal_sub_add_url)).performClick()
        rule.waitForIdle()

        val interval6h = app.getString(R.string.cal_sub_interval_6h)
        val interval12h = app.getString(R.string.cal_sub_interval_12h)
        val interval24h = app.getString(R.string.cal_sub_interval_24h)
        val intervalManual = app.getString(R.string.cal_sub_interval_manual)

        rule.onNodeWithText(interval6h).assertIsDisplayed()
        rule.onNodeWithText(interval12h).assertIsDisplayed()
        rule.onNodeWithText(interval24h).assertIsDisplayed()
        rule.onNodeWithText(intervalManual).assertIsDisplayed()

        rule.onNodeWithText(interval6h).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(interval6h).assertIsSelected()
        saveShot("calendar_sub_sheet_360dp")
    }
}
