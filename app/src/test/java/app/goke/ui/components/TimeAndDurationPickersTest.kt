package app.goke.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Tab
import app.goke.ui.rememberNav
import app.goke.ui.screens.HabitEditScreen
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class TimeAndDurationPickersTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    @Test
    fun durationPickerDlgValidatesBoundsSupportsZeroHintAndConfirmsOnImeDone() {
        var confirmed = -1
        var dismissed = false
        val zeroHintText = "0 means unset"
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                DurationPickerDlg(
                    title = app.getString(R.string.label_lasting),
                    initialMinutes = 0,
                    range = 0..120,
                    zeroHint = zeroHintText,
                    presets = listOf(15, 30, 60, 180),
                    onDismiss = { dismissed = true },
                    onConfirm = { confirmed = it },
                    inputTestTag = "dur_input",
                    confirmTestTag = "dur_confirm",
                )
            }
        }
        rule.waitForIdle()

        // Zero hint is shown and 0 is valid; out-of-range preset (180) is filtered out.
        rule.onNodeWithText(zeroHintText).assertIsDisplayed()
        rule.onNodeWithTag("dur_confirm").assertIsEnabled()
        rule.onNodeWithText(app.getString(R.string.dur_h, 3)).assertDoesNotExist()

        // Out-of-range input disables confirm.
        val input = rule.onNodeWithContentDescription(app.getString(R.string.focus_custom_minutes_label))
        input.performTextClearance()
        input.performTextInput("200")
        rule.waitForIdle()
        rule.onNodeWithTag("dur_confirm").assertIsNotEnabled()

        // Valid input confirms on IME Done action.
        input.performTextClearance()
        input.performTextInput("45")
        rule.waitForIdle()
        input.performImeAction()
        rule.waitForIdle()

        assertEquals(45, confirmed)
        assertTrue(dismissed)
    }

    @Test
    fun segmentedPillAllowReselectTriggersOnActiveSegmentTap() {
        var defaultClicks = 0
        var reselectClicks = 0

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                var selected by remember { mutableIntStateOf(1) }
                Column {
                    SegmentedPill(
                        options = listOf(1 to "A", 2 to "B"),
                        selected = selected,
                        onSelect = {
                            selected = it
                            defaultClicks++
                        },
                        optionTestTag = { "default_$it" },
                    )
                    SegmentedPill(
                        options = listOf(1 to "C", 2 to "D"),
                        selected = 1,
                        onSelect = { reselectClicks++ },
                        allowReselect = true,
                        optionTestTag = { "reselect_$it" },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithTag("default_1").performClick()
        rule.onNodeWithTag("reselect_1").performClick()
        rule.waitForIdle()

        assertEquals(0, defaultClicks)
        assertEquals(1, reselectClicks)
    }

    @Test
    fun habitEditScreenOpensComposeTimePickerDlgForReminderTime() {
        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalApp provides app, LocalActions provides actions, LocalNav provides nav) {
                    HabitEditScreen(id = null, onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.habit_add_reminder_time)).performClick()
        rule.waitForIdle()

        // TimePickerDlg renders inside Compose with OK button and confirms default 09:00.
        rule.onNodeWithText(app.getString(R.string.ok)).assertIsDisplayed().performClick()
        rule.waitForIdle()

        rule.onNodeWithText("09:00").assertIsDisplayed()
    }

    @Test
    fun timePickerDlgConfirmsInitialTime() {
        var picked: LocalTime? = null
        var dismissed = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                TimePickerDlg(
                    initial = LocalTime.of(8, 30),
                    onDismiss = { dismissed = true },
                    onPick = { picked = it },
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(app.getString(R.string.ok)).performClick()
        rule.waitForIdle()

        assertEquals(LocalTime.of(8, 30), picked)
        assertTrue(dismissed)
    }
}
