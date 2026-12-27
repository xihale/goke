package app.goke.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.CountdownSchedule
import app.goke.core.model.Event
import app.goke.core.model.EventKind
import app.goke.core.model.Snapshot
import app.goke.core.model.Source
import app.goke.core.todo.TodoWidgetRange
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.components.ExpressiveGroup
import app.goke.ui.components.FlatOptionRow
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class WidgetConfigScreensTest {
    @get:Rule val rule = createComposeRule()

    private val ctx: Context get() = ApplicationProvider.getApplicationContext()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot $name", file.exists() && file.length() > 10_000L)
    }

    @Test
    fun flatOptionRowAdaptsHorizontalPaddingInsideExpressiveGroup() {
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                Surface {
                    androidx.compose.foundation.layout.Column {
                        FlatOptionRow(
                            label = "Standalone option",
                            selected = true,
                            onClick = {},
                        )
                        ExpressiveGroup {
                            item {
                                FlatOptionRow(
                                    label = "Grouped option",
                                    selected = true,
                                    onClick = {},
                                )
                            }
                        }
                    }
                }
            }
        }

        val standaloneNode = rule.onNodeWithText("Standalone option", useUnmergedTree = true)
        val groupedNode = rule.onNodeWithText("Grouped option", useUnmergedTree = true)

        val standaloneLeft = standaloneNode.getUnclippedBoundsInRoot().left
        val groupedLeft = groupedNode.getUnclippedBoundsInRoot().left

        assertEquals(8.dp.value, standaloneLeft.value, 1f)
        assertEquals(16.dp.value, groupedLeft.value, 1f)

        rule
            .onNodeWithText("Standalone option")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsSelected()
        rule
            .onNodeWithText("Grouped option")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsSelected()
    }

    @Test
    fun todoWidgetConfigScreenSelectsRangeInExpressiveGroupAndSaves() {
        var savedRange: TodoWidgetRange? = null
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                TodoWidgetConfigScreen(
                    initialRange = TodoWidgetRange.TODAY,
                    onBack = {},
                    onSave = { savedRange = it },
                )
            }
        }

        val todayLabel = ctx.getString(TodoWidgetProvider.rangeLabelRes(TodoWidgetRange.TODAY))
        val weekLabel = ctx.getString(TodoWidgetProvider.rangeLabelRes(TodoWidgetRange.THIS_WEEK))
        val monthLabel = ctx.getString(TodoWidgetProvider.rangeLabelRes(TodoWidgetRange.THIS_MONTH))

        rule
            .onNodeWithText(todayLabel)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsSelected()
        rule
            .onNodeWithText(weekLabel)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsNotSelected()
        rule
            .onNodeWithText(monthLabel)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsNotSelected()

        rule.onNodeWithText(weekLabel).performClick()
        rule.waitForIdle()

        rule.onNodeWithText(todayLabel).assertIsNotSelected()
        rule.onNodeWithText(weekLabel).assertIsSelected()

        saveShot("todo_widget_config")

        rule.onNodeWithText(ctx.getString(R.string.save)).performClick()
        rule.waitForIdle()
        assertEquals(TodoWidgetRange.THIS_WEEK, savedRange)
    }

    @Test
    fun countdownWidgetConfigScreenSelectsMilestoneAndSaves() {
        val today = LocalDate.of(2026, 6, 1)
        val snap =
            Snapshot(
                events =
                    listOf(
                        Event(
                            id = "cet6",
                            title = "CET-6",
                            start = today.plusDays(14).atStartOfDay(),
                            end = today.plusDays(14).atTime(LocalTime.of(23, 59)),
                            allDay = true,
                            category = "Exam",
                            kind = EventKind.COUNTDOWN,
                            source = Source.MANUAL,
                            important = true,
                        ),
                        Event(
                            id = "kaoyan",
                            title = "Graduate Entrance Exam",
                            start = today.plusDays(200).atStartOfDay(),
                            end = today.plusDays(200).atTime(LocalTime.of(23, 59)),
                            allDay = true,
                            category = "Goal",
                            kind = EventKind.COUNTDOWN,
                            source = Source.MANUAL,
                        ),
                        Event(
                            id = "os-exam",
                            title = "Operating Systems Final",
                            start = LocalDateTime.of(today.plusDays(5), LocalTime.of(9, 0)),
                            end = LocalDateTime.of(today.plusDays(5), LocalTime.of(11, 0)),
                            allDay = false,
                            kind = EventKind.EXAM,
                            source = Source.MANUAL,
                        ),
                    ),
            )
        val upcoming = CountdownSchedule.build(snap = snap, today = today).upcoming

        var savedEventId: String? = "unset"
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CountdownWidgetConfigScreen(
                    initialEventId = null,
                    upcoming = upcoming,
                    onBack = {},
                    onSave = { savedEventId = it },
                )
            }
        }

        val autoTitle = ctx.getString(R.string.widget_countdown_config_auto_title)
        rule
            .onNodeWithText(autoTitle)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsSelected()
        rule
            .onNodeWithText("CET-6")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsNotSelected()

        rule.onNodeWithText("CET-6").performClick()
        rule.waitForIdle()

        rule.onNodeWithText(autoTitle).assertIsNotSelected()
        rule.onNodeWithText("CET-6").assertIsSelected()

        saveShot("countdown_widget_config_populated")

        rule.onNodeWithText(ctx.getString(R.string.save)).performClick()
        rule.waitForIdle()
        assertEquals("cet6", savedEventId)
    }

    @Test
    fun countdownWidgetConfigScreenRendersEmptyStateWhenNoUpcomingMilestones() {
        var savedEventId: String? = "unset"
        rule.setContent {
            GokeTheme(settings = lightSettings) {
                CountdownWidgetConfigScreen(
                    initialEventId = null,
                    upcoming = emptyList(),
                    onBack = {},
                    onSave = { savedEventId = it },
                )
            }
        }

        val autoTitle = ctx.getString(R.string.widget_countdown_config_auto_title)
        rule
            .onNodeWithText(autoTitle)
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assertIsSelected()

        rule.onNodeWithText(ctx.getString(R.string.countdowns_empty_title)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.widget_countdown_config_empty_list)).assertIsDisplayed()

        saveShot("countdown_widget_config_empty")

        rule.onNodeWithText(ctx.getString(R.string.save)).performClick()
        rule.waitForIdle()
        assertEquals(null, savedEventId)
    }
}
