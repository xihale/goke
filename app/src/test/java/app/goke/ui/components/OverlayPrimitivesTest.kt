package app.goke.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import app.goke.SmokeTestApp
import app.goke.data.Settings
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h915dp-xxhdpi", application = SmokeTestApp::class)
class OverlayPrimitivesTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun confirmDialogSupportsCustomDismissNeutralDangerTagsAndDoubleTapGuard() {
        var confirmCalls = 0
        var neutralCalls = 0
        var dismissCalls = 0

        rule.setContent {
            GokeTheme(Settings()) {
                ConfirmDialog(
                    title = "Confirm Action",
                    text = "Proceed with operation?",
                    confirm = "Save",
                    dismiss = "Keep Going",
                    neutral = "Discard",
                    neutralDanger = true,
                    confirmTag = "confirm_btn",
                    dismissTag = "dismiss_btn",
                    neutralTag = "neutral_btn",
                    onConfirm = { confirmCalls++ },
                    onNeutral = { neutralCalls++ },
                    onDismiss = { dismissCalls++ },
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag("confirm_btn").assertIsDisplayed()
        rule.onNodeWithTag("dismiss_btn").assertIsDisplayed()
        rule.onNodeWithTag("neutral_btn").assertIsDisplayed()
        rule.onNodeWithText("Keep Going").assertIsDisplayed()

        // First tap on neutral triggers callback once; second tap is ignored
        rule.onNodeWithTag("neutral_btn").performClick()
        rule.onNodeWithTag("neutral_btn").performClick()
        rule.waitForIdle()

        assertEquals(0, confirmCalls)
        assertEquals(1, neutralCalls)
        assertEquals(1, dismissCalls)
        rule.onNodeWithTag("confirm_btn").assertIsNotEnabled()
        rule.onNodeWithTag("neutral_btn").assertIsNotEnabled()
    }

    @Test
    fun singleFieldInputDialogAutoFocusesValidatesInlineAndSubmitsOnImeDone() {
        var value by mutableStateOf("250")
        var confirmedValue: String? = null
        var neutralCalls = 0
        var dismissCalls = 0

        rule.setContent {
            val parsed = value.trim().toDoubleOrNull()
            val valid = parsed != null && parsed in 0.0..200.0
            GokeTheme(Settings()) {
                SingleFieldInputDialog(
                    title = "Carryover Hours",
                    value = value,
                    onValueChange = { value = it },
                    onConfirm = { confirmedValue = value },
                    onDismiss = { dismissCalls++ },
                    confirmLabel = "Save",
                    number = true,
                    isError = !valid,
                    supporting = if (!valid) "Out of range" else null,
                    canSubmit = valid,
                    leadingContent = { Text("Leading hint") },
                    neutralLabel = "Reset",
                    onNeutral = { neutralCalls++ },
                    inputTag = "input_field",
                    confirmTag = "input_confirm",
                    neutralTag = "input_neutral",
                )
            }
        }
        rule.waitForIdle()

        // Auto-focused and showing inline error for out-of-range value
        rule.onNodeWithText("Leading hint").assertIsDisplayed()
        rule.onNodeWithText("Out of range").assertIsDisplayed()
        rule.onNodeWithTag("input_confirm").assertIsNotEnabled()
        rule.onNodeWithTag("input_neutral").assertIsDisplayed()

        val textNode = rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText))
        textNode.assertIsFocused()

        // IME Done does not submit while invalid
        textNode.performImeAction()
        rule.waitForIdle()
        assertEquals(null, confirmedValue)
        assertEquals(0, dismissCalls)

        // Enter valid value and submit via IME Done
        textNode.performTextClearance()
        textNode.performTextInput("12.5")
        rule.waitForIdle()
        rule.onNodeWithTag("input_confirm").assertIsEnabled()

        textNode.performImeAction()
        textNode.performImeAction()
        rule.waitForIdle()

        assertEquals("12.5", confirmedValue)
        assertEquals(1, dismissCalls)
        assertEquals(0, neutralCalls)
    }

    @Test
    fun optionPickerSheetExposesRadioSemanticsAndGuardsDuplicateTaps() {
        var pickedCalls = 0
        var lastPicked: Int? = null
        val options =
            listOf(
                OptionPickerItem(value = 0, label = "Never", testTag = "opt_0"),
                OptionPickerItem(value = 15, label = "15 min", detail = "Recommended", testTag = "opt_15"),
                OptionPickerItem(value = 30, label = "30 min", testTag = "opt_30"),
            )

        rule.setContent {
            GokeTheme(Settings()) {
                OptionPickerSheet(
                    title = "Auto Close",
                    options = options,
                    selected = 15,
                    onSelect = {
                        pickedCalls++
                        lastPicked = it
                    },
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText("Auto Close").assertIsDisplayed()
        rule
            .onNodeWithTag("opt_15")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsSelected()
        rule
            .onNodeWithTag("opt_30")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsNotSelected()

        rule.onNodeWithTag("opt_30").performClick()
        rule.onNodeWithTag("opt_0").performClick()
        rule.waitForIdle()

        assertEquals(1, pickedCalls)
        assertEquals(30, lastPicked)
    }
}
