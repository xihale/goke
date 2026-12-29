package app.goke.ui

import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.ui.screens.TodoScreen
import app.goke.ui.theme.GokeTheme
import kotlinx.coroutines.flow.first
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w600dp-h860dp-xhdpi", application = SmokeTestApp::class)
class TodoTopBarLayoutTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun titleFitsAndActionsOverflowCleanly() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.ready.first { it } }
        val nav = Nav(initialTab = Tab.TODO)
        val actions = Actions(app, app.scope, nav)
        val viewport = mutableStateOf(392 to 1f)
        rule.setContent {
            val (width, scale) = viewport.value
            GokeTheme(Settings(darkMode = if (width == 392) DarkMode.DARK else DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalDensity provides Density(LocalDensity.current.density, scale),
                ) {
                    Surface(Modifier.widthIn(max = width.dp)) { TodoScreen() }
                }
            }
        }
        val title = app.getString(R.string.tab_todo)
        val more = app.getString(R.string.more_options)
        for (size in listOf(392 to 1f, 360 to 1f, 430 to 1f, 320 to 1.5f, 260 to 1f, 260 to 2f, 200 to 2f)) {
            rule.runOnIdle { viewport.value = size }
            rule.waitForIdle()
            val layouts = mutableListOf<TextLayoutResult>()
            rule
                .onNodeWithText(title, useUnmergedTree = true)
                .assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val line = layouts.single()
            assertFalse("$title ellipsized at $size", line.isLineEllipsized(0))
            assertEquals("$title truncated at $size", title.length, line.getLineEnd(0, visibleEnd = true))
            rule.onNodeWithContentDescription(more).assertIsDisplayed()
        }
        rule.onNodeWithContentDescription(more).performClick()
        rule.onNodeWithText(app.getString(R.string.todo_multi_select)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.template_manage_title)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.focus_stats_title)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.global_search_open)).assertIsDisplayed()
        rule.onNodeWithText(app.getString(R.string.priority_3)).assertIsDisplayed()
    }

    @Test
    fun wideViewportShowsGlobalSearchInlineWithoutOverflowDuplicate() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        runBlocking { app.repo.ready.first { it } }
        val nav = Nav(initialTab = Tab.TODO)
        val actions = Actions(app, app.scope, nav)
        rule.setContent {
            GokeTheme(Settings(darkMode = DarkMode.LIGHT)) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                ) {
                    Surface(Modifier.widthIn(max = 392.dp)) { TodoScreen() }
                }
            }
        }
        rule.waitForIdle()

        val globalSearchDesc = app.getString(R.string.global_search_open)
        val moreDesc = app.getString(R.string.more_options)
        rule.onNodeWithContentDescription(globalSearchDesc).assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertTrue(nav.globalSearchOpen)

        rule.runOnIdle { nav.globalSearchOpen = false }
        rule.waitForIdle()
        rule.onNodeWithContentDescription(moreDesc).performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText(globalSearchDesc).assertCountEquals(0)
        rule.onNodeWithText(app.getString(R.string.todo_multi_select)).assertIsDisplayed()
    }
}
