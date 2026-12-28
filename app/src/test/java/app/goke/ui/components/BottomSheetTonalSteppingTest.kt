package app.goke.ui.components

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.GokeApp
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.TimetableCell
import app.goke.core.model.Course
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Snapshot
import app.goke.core.recurrence.CourseOccurrence
import app.goke.core.time.SemesterCalendar
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.Actions
import app.goke.ui.LocalActions
import app.goke.ui.LocalApp
import app.goke.ui.LocalNav
import app.goke.ui.Nav
import app.goke.ui.theme.GokeTheme
import app.goke.ui.theme.MintTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
class BottomSheetTonalSteppingTest {
    @get:Rule val rule = createComposeRule()

    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
        )

    private val darkSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.DARK,
        )

    private val amoledSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.DARK,
            amoledBlack = true,
        )

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val file = File("/tmp/$name.png")
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("Expected non-empty screenshot /tmp/$name.png", file.exists() && file.length() > 10_000L)
    }

    @Test
    fun localInBottomSheetAndMintThemeCardStepCorrectlyInModalScopeAndFallback() {
        var outsideInSheet = true
        var outsideCardColor = Color.Unspecified
        var outsideLow = Color.Unspecified
        var scopedInSheet = false
        var scopedCardColor = Color.Unspecified
        var scopedHigh = Color.Unspecified
        var scopedHighest = Color.Unspecified
        var scopedLow = Color.Unspecified
        var sheetOpenReported = false

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                outsideInSheet = LocalInBottomSheet.current
                outsideCardColor = MintTheme.card
                outsideLow = MaterialTheme.colorScheme.surfaceContainerLow

                ProvideMintModalScope(
                    onSheetOpenChange = { sheetOpenReported = it },
                ) {
                    MintBottomSheet(onDismissRequest = {}) {
                        scopedInSheet = LocalInBottomSheet.current
                        scopedCardColor = MintTheme.card
                        scopedLow = MaterialTheme.colorScheme.surfaceContainerLow
                        scopedHigh = MaterialTheme.colorScheme.surfaceContainerHigh
                        scopedHighest = MaterialTheme.colorScheme.surfaceContainerHighest
                        MintCard { Text("Card in modal scope") }
                    }
                }
            }
        }
        rule.waitForIdle()

        assertFalse(outsideInSheet)
        assertEquals(outsideLow, outsideCardColor)
        assertTrue(scopedInSheet)
        assertTrue(sheetOpenReported)
        assertEquals(scopedHigh, scopedCardColor)
        assertNotEquals(scopedLow, scopedCardColor)
        assertNotEquals(scopedHighest, scopedCardColor)
    }

    @Test
    fun fallbackMintBottomSheetProvidesLocalInBottomSheetInDarkAndAmoledModes() {
        var darkInSheet = false
        var darkCard = Color.Unspecified
        var darkLow = Color.Unspecified
        var darkHigh = Color.Unspecified
        var darkHighest = Color.Unspecified
        var mode by mutableStateOf(darkSettings)

        rule.setContent {
            GokeTheme(settings = mode) {
                MintBottomSheet(onDismissRequest = {}) {
                    darkInSheet = LocalInBottomSheet.current
                    darkCard = MintTheme.card
                    darkLow = MaterialTheme.colorScheme.surfaceContainerLow
                    darkHigh = MaterialTheme.colorScheme.surfaceContainerHigh
                    darkHighest = MaterialTheme.colorScheme.surfaceContainerHighest
                    ExpressiveGroup {
                        item { Text("Group item") }
                    }
                }
            }
        }
        rule.waitForIdle()

        assertTrue(darkInSheet)
        assertEquals(darkHigh, darkCard)
        assertNotEquals(darkLow, darkCard)
        assertNotEquals(darkHighest, darkCard)

        mode = amoledSettings
        rule.waitForIdle()

        assertTrue(darkInSheet)
        assertEquals(darkHigh, darkCard)
        assertNotEquals(darkLow, darkCard)
        assertNotEquals(darkHighest, darkCard)
    }

    @Test
    fun dayOverrideSheetSplitsDateRowsIntoSeparateExpressiveGroupItemsAndCapturesShots() {
        val week1Monday = LocalDate.of(2026, 9, 7)
        val wedWeek1 = LocalDate.of(2026, 9, 9)
        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = week1Monday,
                totalWeeks = 18,
                periods = GdutPeriods.default,
            )
        val snap =
            Snapshot(
                semesters = listOf(sem),
                courses =
                    listOf(
                        Course(
                            id = "c-wed",
                            semesterId = "sem-1",
                            name = "高等数学",
                            dayOfWeek = 3,
                            startPeriod = 1,
                            endPeriod = 2,
                            weeks = setOf(1),
                            room = "教1-201",
                        ),
                    ),
            )

        var currentSettings by mutableStateOf(lightSettings)
        rule.setContent {
            GokeTheme(settings = currentSettings) {
                ProvideMintModalScope {
                    DayOverrideSheet(
                        visible = true,
                        semester = sem,
                        snapshot = snap,
                        initialDate = wedWeek1,
                        weekendsHidden = true,
                        onApply = {},
                        onRevert = {},
                        onDismiss = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        val sourceLabel = ctx.getString(R.string.day_override_source_date)
        val targetLabel = ctx.getString(R.string.day_override_target_date)
        val sourceBounds = rule.onNodeWithText(sourceLabel).getUnclippedBoundsInRoot()
        val targetBounds = rule.onNodeWithText(targetLabel).getUnclippedBoundsInRoot()
        assertTrue(
            "Expected target date row (${targetBounds.top}) to be separated below source date row (${sourceBounds.bottom})",
            targetBounds.top > sourceBounds.bottom,
        )
        saveShot("sheet_tonal_day_override_light")

        currentSettings = darkSettings
        rule.waitForIdle()
        saveShot("sheet_tonal_day_override_dark")

        // Switch to Cancel mode: target date row disappears
        rule.onNodeWithText(ctx.getString(R.string.day_override_mode_cancel)).performClick()
        rule.waitForIdle()
        rule.onNodeWithText(sourceLabel).assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText(targetLabel).fetchSemanticsNodes().size)
    }

    @Test
    fun courseSheetCoordinatesWithMintModalScopeAndCapturesShot() {
        val app = ApplicationProvider.getApplicationContext<GokeApp>()
        val sem =
            Semester(
                id = "sem-test",
                name = "2026 秋季",
                week1Monday = LocalDate.of(2026, 9, 7),
                totalWeeks = 18,
                periods = GdutPeriods.default,
            )
        val cal = SemesterCalendar(sem)
        val monday = cal.dateOf(2, 1)
        val course =
            Course(
                id = "c-1",
                semesterId = sem.id,
                name = "高等数学",
                room = "教二-204",
                teacher = "张教授",
                dayOfWeek = 1,
                startPeriod = 1,
                endPeriod = 2,
                weeks = (1..16).toSet(),
                colorIndex = 0,
            )
        val occ =
            CourseOccurrence(
                course = course,
                week = 2,
                originalWeek = 2,
                date = monday,
                start = monday.atTime(8, 30),
                end = monday.atTime(10, 5),
                startPeriod = 1,
                endPeriod = 2,
                room = course.room,
                rescheduled = false,
            )
        val snap = Snapshot(semesters = listOf(sem), courses = listOf(course))
        var sheetOpen by mutableStateOf(false)

        rule.setContent {
            val nav = remember { Nav() }
            val scope = rememberCoroutineScope()
            val actions = remember(app, scope, nav) { Actions(app, scope, nav) }
            GokeTheme(settings = lightSettings) {
                CompositionLocalProvider(
                    LocalApp provides app,
                    LocalNav provides nav,
                    LocalActions provides actions,
                ) {
                    ProvideMintModalScope(
                        onSheetOpenChange = { sheetOpen = it },
                    ) {
                        Column(Modifier.testTag("host")) {
                            CourseSheet(
                                cell = TimetableCell(occ, CellKind.NORMAL),
                                sem = sem,
                                snap = snap,
                                cal = cal,
                                nowState = remember { mutableStateOf(LocalDateTime.of(monday, LocalTime.of(8, 0))) },
                                today = monday,
                                onDismiss = {},
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()

        assertTrue("CourseSheet should register with LocalMintModalScope", sheetOpen)
        rule.onNodeWithText(course.name).assertIsDisplayed()
        saveShot("sheet_tonal_course_light")
    }
}
