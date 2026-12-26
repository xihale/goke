package app.goke.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class MintContentSwapTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    @Test
    fun swapsContentAcrossStatesWithDefaultMotion() {
        var panel by mutableStateOf("first")
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    MintContentSwap(targetState = panel, label = "test-swap") { current ->
                        Text("Panel:$current")
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Panel:first").assertIsDisplayed()

        panel = "second"
        rule.waitForIdle()
        rule.onNodeWithText("Panel:second").assertIsDisplayed()
        rule.onNodeWithText("Panel:first").assertDoesNotExist()
    }

    @Test
    fun snapsImmediatelyWhenReduceMotionIsEnabled() {
        var panel by mutableStateOf("alpha")
        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    MintContentSwap(
                        targetState = panel,
                        animateSize = true,
                        label = "test-reduce-swap",
                    ) { current ->
                        Box(Modifier.height(if (current == "alpha") 40.dp else 120.dp)) {
                            Text("Reduce:$current")
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("Reduce:alpha").assertIsDisplayed()

        rule.runOnUiThread {
            panel = "beta"
            Snapshot.sendApplyNotifications()
        }
        // With LocalReduceMotion = true, advancing one frame settles immediately with no exiting ghost node
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("Reduce:beta").assertIsDisplayed()
        rule.onNodeWithText("Reduce:alpha").assertDoesNotExist()
    }

    @Test
    fun swapsContentWithSizeTransformEnabled() {
        var expanded by mutableStateOf(false)
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    MintContentSwap(
                        targetState = expanded,
                        animateSize = true,
                        label = "test-size-swap",
                    ) { isExpanded ->
                        Box(Modifier.height(if (isExpanded) 140.dp else 48.dp)) {
                            Text(if (isExpanded) "TallPanel" else "ShortPanel")
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("ShortPanel").assertIsDisplayed()

        expanded = true
        rule.waitForIdle()
        rule.onNodeWithText("TallPanel").assertIsDisplayed()
        rule.onNodeWithText("ShortPanel").assertDoesNotExist()
    }
}
