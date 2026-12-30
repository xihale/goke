package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.change.Edits
import app.goke.core.jxfw.JxfwSliderChallenge
import app.goke.core.model.TaskList
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.data.TimetableCardStyle
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.LocalTabVisible
import app.goke.ui.Tab
import app.goke.ui.rememberNav
import app.goke.ui.screens.TimetableStyleScreen
import app.goke.ui.screens.TodoScreen
import app.goke.ui.theme.ExtendedCourseColorPresets
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.LocalReduceMotion
import app.goke.ui.weekdayShort
import app.goke.ui.yearMonth
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class PickersCaptchaTrayMotionTest {
    @get:Rule
    val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<GokeApp>()

    private val ctx get() = ApplicationProvider.getApplicationContext<Context>()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun hasRole(expected: Role): SemanticsMatcher = SemanticsMatcher.expectValue(SemanticsProperties.Role, expected)

    private fun fakeCaptchaImages(): CaptchaImages {
        val bg = Bitmap.createBitmap(280, 155, Bitmap.Config.ARGB_8888).asImageBitmap()
        val piece = Bitmap.createBitmap(44, 155, Bitmap.Config.ARGB_8888).asImageBitmap()
        return CaptchaImages(background = bg, piece = piece, pieceWidth = 44)
    }

    private val sampleChallenge =
        JxfwSliderChallenge(
            background = byteArrayOf(1, 2, 3),
            piece = byteArrayOf(4, 5, 6),
            canvasLength = 280,
            canvasHeight = 155,
        )

    @Test
    fun sliderCaptchaSheetTrackAnimatesInOutAndSnapsUnderReduceMotion() {
        verifySliderCaptchaTrackFlow(reduceMotion = false)
    }

    @Test
    fun sliderCaptchaSheetTrackSnapsCleanlyWhenReduceMotionEnabled() {
        verifySliderCaptchaTrackFlow(reduceMotion = true)
    }

    private fun verifySliderCaptchaTrackFlow(reduceMotion: Boolean) {
        var loadingState by mutableStateOf(true)
        var challengeState by mutableStateOf<JxfwSliderChallenge?>(null)
        val decodeGate = CompletableDeferred<CaptchaImages?>()
        val hint = ctx.getString(R.string.jxfw_captcha_hint)

        rule.mainClock.autoAdvance = false
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    Box(Modifier.fillMaxSize()) {
                        SliderCaptchaSheetContent(
                            challenge = challengeState,
                            loading = loadingState,
                            verifying = false,
                            error = null,
                            onSubmit = { _, _, _ -> },
                            onRefresh = {},
                            onDismiss = {},
                            decodeImages = { decodeGate.await() },
                        )
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()

        // Loading state hides the slider track
        rule.onNodeWithContentDescription(hint).assertDoesNotExist()

        // Transition to Decoding: track enters with handle disabled
        rule.runOnIdle {
            loadingState = false
            challengeState = sampleChallenge
        }
        if (reduceMotion) {
            repeat(4) {
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
            }
        } else {
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
        }
        rule.onNodeWithContentDescription(hint).assertIsDisplayed().assertIsNotEnabled()

        // Complete decode: handle becomes enabled and transitions color
        decodeGate.complete(fakeCaptchaImages())
        if (reduceMotion) {
            repeat(4) {
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
            }
        } else {
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
        }
        rule.onNodeWithContentDescription(hint).assertIsDisplayed().assertIsEnabled()

        // Transition back to Loading: track exits cleanly
        rule.runOnIdle {
            loadingState = true
            challengeState = null
        }
        if (reduceMotion) {
            repeat(4) {
                rule.mainClock.advanceTimeByFrame()
                rule.waitForIdle()
            }
            rule.onNodeWithContentDescription(hint).assertDoesNotExist()
        } else {
            // Mid-exit frame retains the track while shrinking
            rule.mainClock.advanceTimeBy(16)
            rule.waitForIdle()
            rule.onNodeWithContentDescription(hint).assertExists()
            // After settling, track is removed
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
            rule.onNodeWithContentDescription(hint).assertDoesNotExist()
        }
    }

    @Test
    fun pickersAndMonthPagerAnimateAndRespectReduceMotion() {
        verifyPickersAndMonthPager(reduceMotion = false)
    }

    @Test
    fun pickersAndMonthPagerSnapUnderReduceMotion() {
        verifyPickersAndMonthPager(reduceMotion = true)
    }

    private fun verifyPickersAndMonthPager(reduceMotion: Boolean) {
        val defaultLabel = ctx.getString(R.string.timetable_accent_default)
        val initialMonth = YearMonth.of(2026, 4)
        var pickedDate: LocalDate? = null
        var pickedCustom: Int? = null

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(LocalReduceMotion provides reduceMotion) {
                    var selectedColor by remember { mutableStateOf<Int?>(null) }
                    var customColor by remember { mutableStateOf<Int?>(null) }
                    var selectedDay by remember { mutableIntStateOf(1) }
                    var selectedDate by remember { mutableStateOf<LocalDate?>(LocalDate.of(2026, 4, 10)) }
                    ProvideMintModalScope {
                        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                            WeekdaySelector(
                                selectedDay = selectedDay,
                                onSelect = { selectedDay = it },
                                label = "Days",
                            )
                            ColorPicker(
                                selected = selectedColor,
                                onSelect = { selectedColor = it },
                                customColor = customColor,
                                onCustomColorChange = {
                                    customColor = it
                                    pickedCustom = it
                                },
                                defaultOptionLabel = defaultLabel,
                                onSelectDefault = { selectedColor = null },
                                swatchTestTagPrefix = "motion_color_",
                            )
                            MonthPager(
                                selected = selectedDate,
                                initial = initialMonth,
                                onPick = {
                                    selectedDate = it
                                    pickedDate = it
                                },
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        // WeekdaySelector selection transition
        val tue = ctx.weekdayShort(2)
        rule
            .onNode(
                hasRole(Role.RadioButton) and
                    SemanticsMatcher.expectValue(
                        SemanticsProperties.Text,
                        listOf(
                            androidx.compose.ui.text
                                .AnnotatedString(tue),
                        ),
                    ),
            ).performClick()
        rule.waitForIdle()

        // ColorPicker default -> palette swatch -> custom color dialog preset -> back to default
        rule.onNodeWithTag("motion_color_2").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("motion_color_2").assertIsSelected()
        rule.onNodeWithText(defaultLabel).assertIsNotSelected()

        val customDesc = ctx.getString(R.string.course_custom_color)
        rule.onNodeWithContentDescription(customDesc).performClick()
        rule.waitForIdle()
        val presetHex = formatHexColor(ExtendedCourseColorPresets.first())
        rule.onNodeWithContentDescription(presetHex).performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription(presetHex).assertIsSelected()
        rule.onNodeWithText(ctx.getString(R.string.ok)).assertIsEnabled().performClick()
        rule.waitForIdle()
        assertEquals(ExtendedCourseColorPresets.first(), pickedCustom)
        rule.onNodeWithContentDescription(customDesc).assertIsSelected()

        rule.onNodeWithText(defaultLabel).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(defaultLabel).assertIsSelected()

        // MonthPager next month scroll and day selection
        val nextDesc = ctx.getString(R.string.a11y_next_month)
        rule.onNodeWithContentDescription(nextDesc).performClick()
        rule.waitForIdle()
        val nextMonthTitle = ctx.yearMonth(initialMonth.plusMonths(1).atDay(1))
        rule.onNodeWithText(nextMonthTitle).assertIsDisplayed()

        rule.onAllNodesWithText("15")[0].performClick()
        rule.waitForIdle()
        assertEquals(LocalDate.of(2026, 5, 15), pickedDate)
    }

    @Test
    fun todoListTrayAndViewOptionsResetAnimateAndRespectReduceMotion() {
        verifyTodoTrayAndViewOptions(reduceMotion = true)
    }

    @Test
    fun todoListTrayAndViewOptionsResetAnimateNormally() {
        verifyTodoTrayAndViewOptions(reduceMotion = false)
    }

    private fun verifyTodoTrayAndViewOptions(reduceMotion: Boolean) {
        val list = TaskList(id = "motion-list-1", name = "课程清单", sort = 0, updatedAt = 1L)
        runBlocking {
            app.repo.load()
            val nowMs = System.currentTimeMillis()
            val snap =
                app.repo.snapshot.value
                    .live()
            snap.lists.forEach { app.repo.commit(Edits.delete(app.repo.snapshot.value, it, "cleanup", nowMs)) }
            app.repo.commit(Edits.save(app.repo.snapshot.value, list, "seed list", nowMs))
        }

        rule.setContent {
            val nav = rememberNav(initialTab = Tab.TODO)
            val scope = rememberCoroutineScope()
            val actions = remember { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalActions provides actions,
                    LocalNav provides nav,
                    LocalTabVisible provides remember { mutableStateOf(true) },
                    LocalReduceMotion provides reduceMotion,
                ) {
                    TodoScreen()
                }
            }
        }
        rule.waitForIdle()

        // Open list tray: initially Rename/Delete are hidden
        val allListsLabel = ctx.getString(R.string.todo_all_lists)
        val renameLabel = ctx.getString(R.string.list_rename_action)
        val deleteLabel = ctx.getString(R.string.delete)
        rule.onNodeWithText(allListsLabel).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(renameLabel).assertDoesNotExist()
        rule.onNodeWithText(deleteLabel).assertDoesNotExist()

        // Select a list -> reopen tray -> Rename/Delete appear
        rule.onNodeWithText("课程清单").performClick()
        rule.waitForIdle()
        rule.onAllNodesWithText("课程清单")[0].performClick()
        rule.waitForIdle()
        rule.onNodeWithText(renameLabel).assertIsDisplayed()
        rule.onNodeWithText(deleteLabel).assertIsDisplayed()

        // Switch back to All lists -> Rename/Delete animate out cleanly
        rule.onNodeWithText(allListsLabel).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(renameLabel).assertDoesNotExist()

        // Open view options sheet -> change sort -> Reset appears -> tap Reset -> Reset disappears
        rule.onNodeWithText(ctx.getString(R.string.todo_view_options)).performClick()
        rule.waitForIdle()
        val resetLabel = ctx.getString(R.string.todo_view_options_reset)
        rule.onNodeWithText(resetLabel).assertDoesNotExist()
        rule.onNodeWithText(ctx.getString(R.string.todo_sort_by_title)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(resetLabel).assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNodeWithText(resetLabel).assertDoesNotExist()
    }

    @Test
    fun timetableStyleWallpaperControlsToggleCleanlyUnderReduceMotion() {
        val styleWithWallpaper =
            TimetableCardStyle.Default.copy(
                wallpaperUpdatedAt = 1_000L,
                wallpaperScale = 1.25f,
            )
        val settings = lightSettings.copy(timetableCardStyle = styleWithWallpaper)
        app.settings.update { settings }

        rule.setContent {
            GokeTheme(settings = settings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalReduceMotion provides true,
                ) {
                    TimetableStyleScreen(onBack = {})
                }
            }
        }
        rule.waitForIdle()

        rule.onNodeWithContentDescription(ctx.getString(R.string.timetable_wallpaper_remove)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_wallpaper_adjust)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_wallpaper_change)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_wallpaper_pick)).assertDoesNotExist()

        // Remove wallpaper via confirmation dialog -> Pick button appears, Adjust/Change disappear
        rule.onNodeWithContentDescription(ctx.getString(R.string.timetable_wallpaper_remove)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(ctx.getString(R.string.timetable_wallpaper_remove)).performClick()
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.timetable_wallpaper_pick)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_wallpaper_adjust)).assertDoesNotExist()
        rule.onNodeWithText(ctx.getString(R.string.timetable_wallpaper_change)).assertDoesNotExist()
    }
}
