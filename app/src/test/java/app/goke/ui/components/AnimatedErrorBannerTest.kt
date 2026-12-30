package app.goke.ui.components

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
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
class AnimatedErrorBannerTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    @Test
    fun preservesCachedErrorMessageDuringExitAndRemovesAfterCollapse() {
        var error by mutableStateOf<String?>("Network timeout")
        rule.mainClock.autoAdvance = false

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides false) {
                    AnimatedErrorBanner(error = error, label = "test-error") { message ->
                        MintErrorBanner(message = message)
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(500L)
        rule.onNodeWithText("Network timeout").assertIsDisplayed()

        rule.runOnUiThread {
            error = null
            Snapshot.sendApplyNotifications()
        }
        // Mid-exit: cached error message remains mounted while shrinking out
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeBy(32L)
        rule.onNodeWithText("Network timeout").assertExists()

        // Once the exit animation finishes, the node is disposed
        rule.mainClock.advanceTimeBy(1_000L)
        rule.onNodeWithText("Network timeout").assertDoesNotExist()
    }

    @Test
    fun snapsImmediatelyWhenReduceMotionIsEnabled() {
        var error by mutableStateOf<String?>(null)
        rule.mainClock.autoAdvance = false

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides true) {
                    AnimatedErrorBanner(error = error, label = "test-reduce-error") { message ->
                        MintErrorBanner(message = message)
                    }
                }
            }
        }
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("Server unavailable").assertDoesNotExist()

        rule.runOnUiThread {
            error = "Server unavailable"
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("Server unavailable").assertIsDisplayed()

        rule.runOnUiThread {
            error = null
            Snapshot.sendApplyNotifications()
        }
        rule.mainClock.advanceTimeByFrame()
        rule.mainClock.advanceTimeByFrame()
        rule.onNodeWithText("Server unavailable").assertDoesNotExist()
    }

    @Test
    fun booleanOverloadTogglesVisibilityUnderDefaultAndReduceMotion() {
        var visible by mutableStateOf(false)
        var reduceMotion by mutableStateOf(false)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    AnimatedErrorBanner(visible = visible, label = "test-bool-error") {
                        MintErrorBanner(message = "Insecure HTTP warning")
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("Insecure HTTP warning").assertDoesNotExist()

        visible = true
        rule.waitForIdle()
        rule.onNodeWithText("Insecure HTTP warning").assertIsDisplayed()

        reduceMotion = true
        visible = false
        rule.waitForIdle()
        rule.onNodeWithText("Insecure HTTP warning").assertDoesNotExist()
    }
}
