package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.model.Freq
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
import app.goke.ui.screens.RepeatPickDialog
import app.goke.ui.theme.GokeTheme
import app.goke.ui.weekdayShort
import org.junit.Assert.assertEquals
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class UnifiedPickersTest {
    @get:Rule
    val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private fun hasRole(expected: Role): SemanticsMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, expected)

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

    @Test
    fun hexColorParserSanitizerAndFormatterHandleValidAndInvalidInputs() {
        assertEquals(0xFF1A2B3C.toInt(), parseHexColorArgb("#1A2B3C"))
        assertEquals(0xFF1A2B3C.toInt(), parseHexColorArgb(" 1a2b3c "))
        assertNull(parseHexColorArgb("#12345"))
        assertNull(parseHexColorArgb("#1234567"))
        assertNull(parseHexColorArgb("#GGGGGG"))
        assertNull(parseHexColorArgb(""))

        assertEquals("#1A2B3C", sanitizeHexColorInput("#1A2B3C99xyz"))
        assertEquals("aB12", sanitizeHexColorInput("aB-12!"))
        assertEquals("#1A2B3C", formatHexColor(0x001A2B3C))
        assertEquals("#00FF08", formatHexColor(0xFF00FF08.toInt()))
    }

    @Test
    fun colorPickerExposesRadioSemanticsLabelsTagsAndDefaultReset() {
        val defaultLabel = ctx.getString(R.string.timetable_accent_default)
        var picked: Int? = null

        rule.setContent {
            GokeTheme(Settings(themeSource = ThemeSource.CUSTOM, darkMode = DarkMode.LIGHT)) {
                var selected by remember { mutableStateOf<Int?>(null) }
                ColorPicker(
                    selected = selected,
                    onSelect = {
                        selected = it
                        picked = it
                    },
                    defaultOptionLabel = defaultLabel,
                    onSelectDefault = {
                        selected = null
                        picked = null
                    },
                    swatchTestTagPrefix = "accent_color_",
                )
            }
        }

        rule.onNodeWithText(defaultLabel).assert(hasRole(Role.RadioButton)).assertIsSelected()
        for (i in 0 until 8) {
            val label = ctx.getString(R.string.color_n, i + 1)
            rule
                .onNodeWithTag("accent_color_$i")
                .assert(hasRole(Role.RadioButton))
                .assertIsNotSelected()
            rule.onNodeWithContentDescription(label).assertIsDisplayed()
        }

        rule.onNodeWithTag("accent_color_3").performClick()
        rule.waitForIdle()
        assertEquals(3, picked)
        rule.onNodeWithTag("accent_color_3").assertIsSelected()
        rule.onNodeWithText(defaultLabel).assertIsNotSelected()

        rule.onNodeWithText(defaultLabel).performClick()
        rule.waitForIdle()
        assertNull(picked)
        rule.onNodeWithText(defaultLabel).assertIsSelected()
        rule.onNodeWithTag("accent_color_3").assertIsNotSelected()
    }

    @Test
    fun colorPickerCustomDialogValidatesHexInlineAndCommits() {
        var customColor: Int? = null

        rule.setContent {
            GokeTheme(Settings(themeSource = ThemeSource.CUSTOM, darkMode = DarkMode.LIGHT)) {
                var selected by remember { mutableIntStateOf(0) }
                var custom by remember { mutableStateOf<Int?>(null) }
                ColorPicker(
                    selected = selected,
                    onSelect = { selected = it },
                    customColor = custom,
                    onCustomColorChange = {
                        custom = it
                        customColor = it
                    },
                )
            }
        }

        val customDesc = ctx.getString(R.string.course_custom_color)
        rule.onNodeWithContentDescription(customDesc).assert(hasRole(Role.Button)).performClick()
        rule.waitForIdle()

        val okLabel = ctx.getString(R.string.ok)
        val invalidHint = ctx.getString(R.string.theme_hex_invalid)

        rule.onNode(hasSetTextAction()).performTextReplacement("#123")
        rule.waitForIdle()
        rule.onNodeWithText(invalidHint).assertIsDisplayed()
        rule.onNodeWithText(okLabel).assertIsNotEnabled()

        rule.onNode(hasSetTextAction()).performTextReplacement("#336699")
        rule.waitForIdle()
        rule.onNodeWithText(invalidHint).assertDoesNotExist()
        rule.onNodeWithText(okLabel).assertIsEnabled().performClick()
        rule.waitForIdle()

        assertEquals(0xFF336699.toInt(), customColor)
    }

    @Test
    fun hsvHexColorEditorCommitsValidHexAndReportsInvalidInline() {
        var committed: Int? = null
        var lastValid: Int? = 0xFF2B6CB0.toInt()

        rule.setContent {
            GokeTheme(Settings(themeSource = ThemeSource.CUSTOM, darkMode = DarkMode.LIGHT)) {
                var current by remember { mutableIntStateOf(0xFF2B6CB0.toInt()) }
                HsvHexColorEditor(
                    argb = current,
                    onColorChange = { current = it },
                    onColorCommit = { committed = it },
                    onValidHexChange = { lastValid = it },
                )
            }
        }

        val invalidHint = ctx.getString(R.string.theme_hex_invalid)
        rule.onNode(hasSetTextAction()).performTextReplacement("#12")
        rule.waitForIdle()
        assertNull(lastValid)
        assertNull(committed)
        rule.onNodeWithText(invalidHint).assertIsDisplayed()

        rule.onNode(hasSetTextAction()).performTextReplacement("#44AA88")
        rule.waitForIdle()
        assertEquals(0xFF44AA88.toInt(), lastValid)
        assertEquals(0xFF44AA88.toInt(), committed)
        rule.onNodeWithText(invalidHint).assertDoesNotExist()
    }

    @Test
    fun weekdaySelectorSingleAndMultiSelectExposeRolesAndMinOneGuard() {
        var singlePicked = 1
        var multiPicked = setOf(1, 3)

        rule.setContent {
            GokeTheme(Settings(themeSource = ThemeSource.CUSTOM, darkMode = DarkMode.LIGHT)) {
                var day by remember { mutableIntStateOf(1) }
                var days by remember { mutableStateOf(setOf(1, 3)) }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    WeekdaySelector(
                        selectedDay = day,
                        onSelect = {
                            day = it
                            singlePicked = it
                        },
                        label = "Single",
                    )
                    WeekdaySelector(
                        selectedDays = days,
                        onSelectedDaysChange = {
                            days = it
                            multiPicked = it
                        },
                        label = "Multi",
                        requireAtLeastOne = true,
                    )
                }
            }
        }

        val mon = ctx.weekdayShort(1)
        val wed = ctx.weekdayShort(3)
        val fri = ctx.weekdayShort(5)

        // Single-select uses Role.RadioButton
        rule
            .onNode(
                hasRole(Role.RadioButton) and
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.Text,
                        listOf(
                            androidx.compose.ui.text
                                .AnnotatedString(mon),
                        ),
                    ),
            ).assertIsSelected()
        rule
            .onNode(
                hasRole(Role.RadioButton) and
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.Text,
                        listOf(
                            androidx.compose.ui.text
                                .AnnotatedString(fri),
                        ),
                    ),
            ).performClick()
        rule.waitForIdle()
        assertEquals(5, singlePicked)

        // Multi-select uses Role.Checkbox and prevents removing the last day
        val monCheckbox =
            rule.onNode(
                hasRole(Role.Checkbox) and
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.Text,
                        listOf(
                            androidx.compose.ui.text
                                .AnnotatedString(mon),
                        ),
                    ),
            )
        val wedCheckbox =
            rule.onNode(
                hasRole(Role.Checkbox) and
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.Text,
                        listOf(
                            androidx.compose.ui.text
                                .AnnotatedString(wed),
                        ),
                    ),
            )
        monCheckbox.assertIsSelected()
        wedCheckbox.assertIsSelected()

        monCheckbox.performClick()
        rule.waitForIdle()
        assertEquals(setOf(3), multiPicked)
        monCheckbox.assertIsNotSelected()

        // Trying to uncheck the last selected day keeps it selected
        wedCheckbox.performClick()
        rule.waitForIdle()
        assertEquals(setOf(3), multiPicked)
        wedCheckbox.assertIsSelected()
    }

    @Test
    fun compactStepperRespectsBounds() {
        val downDesc = ctx.getString(R.string.repeat_interval_down)
        val upDesc = ctx.getString(R.string.repeat_interval_up)
        var stepValue = 1

        rule.setContent {
            GokeTheme(Settings(themeSource = ThemeSource.CUSTOM, darkMode = DarkMode.LIGHT)) {
                var v by remember { mutableIntStateOf(1) }
                CompactStepper(
                    value = v,
                    min = 1,
                    max = 3,
                    onChange = {
                        v = it
                        stepValue = it
                    },
                    decreaseContentDescription = downDesc,
                    increaseContentDescription = upDesc,
                )
            }
        }

        rule.onNodeWithContentDescription(downDesc).assert(hasRole(Role.Button)).assertIsNotEnabled()
        rule
            .onNodeWithContentDescription(upDesc)
            .assert(hasRole(Role.Button))
            .assertIsEnabled()
            .performClick()
        rule.waitForIdle()
        assertEquals(2, stepValue)
        rule.onNodeWithContentDescription(downDesc).assertIsEnabled()

        rule.onNodeWithContentDescription(upDesc).performClick()
        rule.waitForIdle()
        assertEquals(3, stepValue)
        rule.onNodeWithContentDescription(upDesc).assertIsNotEnabled()
    }

    @Test
    fun repeatPickDialogCustomPageUsesUnifiedWeekdaySelectorAndStepper() {
        val anchor = LocalDate.of(2026, 4, 6) // Monday
        rule.setContent {
            GokeTheme(Settings(themeSource = ThemeSource.CUSTOM, darkMode = DarkMode.LIGHT)) {
                RepeatPickDialog(
                    anchor = anchor,
                    freqInitial = Freq.WEEKLY,
                    intervalInitial = 2,
                    byDaysInitial = setOf(1, 3),
                    byMonthsInitial = emptySet(),
                    untilInitial = null,
                    semesterEnd = null,
                    startCustomPage = true,
                    onDismiss = {},
                    onPick = { _, _, _, _, _ -> },
                )
            }
        }
        rule.waitForIdle()

        val downDesc = ctx.getString(R.string.repeat_interval_down)
        val upDesc = ctx.getString(R.string.repeat_interval_up)
        rule.onNodeWithContentDescription(downDesc).assert(hasRole(Role.Button)).assertIsEnabled()
        rule.onNodeWithContentDescription(upDesc).assert(hasRole(Role.Button)).assertIsEnabled()

        val weekUnit = ctx.getString(R.string.detail_editor_unit_week)
        rule.onNodeWithText(weekUnit).assert(hasRole(Role.RadioButton)).assertIsSelected()

        val mon = ctx.weekdayShort(1)
        rule
            .onNode(
                hasRole(Role.Checkbox) and
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.Text,
                        listOf(
                            androidx.compose.ui.text
                                .AnnotatedString(mon),
                        ),
                    ),
            ).assertIsSelected()
    }

    @Test
    fun captureUnifiedPickersPreviewScreenshot() {
        rule.setContent {
            GokeTheme(Settings(themeSource = ThemeSource.CUSTOM, seedColor = 0xFF2B6CB0.toInt(), darkMode = DarkMode.LIGHT)) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text("Palette + Custom", style = MaterialTheme.typography.labelLarge)
                    ColorPicker(selected = 2, onSelect = {}, customColor = null, onCustomColorChange = {})

                    Text("Palette + Default", style = MaterialTheme.typography.labelLarge)
                    ColorPicker(
                        selected = 4,
                        onSelect = {},
                        defaultOptionLabel = ctx.getString(R.string.timetable_accent_default),
                        onSelectDefault = {},
                        swatchTestTagPrefix = "accent_color_",
                    )

                    WeekdaySelector(selectedDay = 2, onSelect = {}, label = "Single-select Weekday")
                    WeekdaySelector(selectedDays = setOf(1, 3, 5), onSelectedDaysChange = {}, label = "Multi-select Weekday")

                    CompactStepper(value = 2, min = 1, max = 99, onChange = {})

                    HsvHexColorEditor(argb = 0xFF2B6CB0.toInt(), onColorChange = {})
                }
            }
        }
        rule.waitForIdle()

        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val out = File("/tmp/unified_pickers_preview.png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected preview screenshot", out.exists() && out.length() > 5_000L)
    }
}
