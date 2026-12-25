package app.goke.ui.components

import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class SwitchRowTest {
    @get:Rule val rule = createComposeRule()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    @Test
    fun switchRowMergesSemanticsAndTogglesOnRowClick() {
        var latestValue = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                var checked by remember { mutableStateOf(false) }
                Surface {
                    SwitchRow(
                        title = "Enable notifications",
                        subtitle = "Persistent reminder before class",
                        checked = checked,
                        onChange = {
                            checked = it
                            latestValue = it
                        },
                    )
                }
            }
        }

        // Only one merged toggleable node should exist (not a separate inner Switch node)
        rule.onAllNodes(isToggleable()).assertCountEquals(1)

        val rowNode = rule.onNodeWithText("Enable notifications")
        rowNode
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsEnabled()
            .assertIsOff()

        rowNode.performClick()
        rule.waitForIdle()

        assertEquals(true, latestValue)
        rowNode.assertIsOn()
    }

    @Test
    fun disabledSwitchRowDoesNotToggleOnClick() {
        var changeCalls = 0
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                Surface {
                    SwitchRow(
                        title = "Persistent reminder",
                        subtitle = "Select at least one reminder time",
                        checked = false,
                        enabled = false,
                        onChange = { changeCalls++ },
                    )
                }
            }
        }

        val rowNode = rule.onNodeWithText("Persistent reminder")
        rowNode
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assertIsNotEnabled()
            .assertIsOff()

        rowNode.performClick()
        rule.waitForIdle()

        assertEquals(0, changeCalls)
        rowNode.assertIsOff()
    }
}
