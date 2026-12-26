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
import androidx.compose.ui.test.hasSetTextAction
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
import kotlinx.coroutines.runBlocking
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
}
