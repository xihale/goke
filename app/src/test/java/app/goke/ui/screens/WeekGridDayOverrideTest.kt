package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.TimetableCell
import app.goke.core.model.Course
import app.goke.core.model.DayScheduleOverride
import app.goke.core.model.DayScheduleOverrideMode
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Source
import app.goke.core.model.Task
import app.goke.core.recurrence.CourseExpander
import app.goke.core.time.SemesterCalendar
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.ui.theme.GokeTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class WeekGridDayOverrideTest {
    @get:Rule val rule = createComposeRule()

    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
            showWeekend = false,
        )

    private val week1Monday: LocalDate = LocalDate.of(2026, 9, 7)

    private fun baseCourse(
        id: String,
        name: String,
        dayOfWeek: Int,
        startPeriod: Int = 1,
        endPeriod: Int = 2,
    ) = Course(
        id = id,
        semesterId = "sem-1",
        name = name,
        dayOfWeek = dayOfWeek,
        startPeriod = startPeriod,
        endPeriod = endPeriod,
        weeks = (1..16).toSet(),
        room = "教1-201",
    )

    @Test
    fun resolveEffectiveShowWeekendExpandsOnlyMakeupWeeksWithWeekendOverrides() {
        val wedWeek5 = LocalDate.of(2026, 10, 7)
        val satWeek5 = LocalDate.of(2026, 10, 10)
        val ov =
            DayScheduleOverride(
                id = "ov-1",
                mode = DayScheduleOverrideMode.MOVE,
                sourceDate = wedWeek5,
                targetDate = satWeek5,
                label = "国庆调休",
            )
        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = week1Monday,
                totalWeeks = 18,
                periods = GdutPeriods.default,
                dayOverrides = listOf(ov),
                showWeekendOverride = null,
            )
        val wedCourse = baseCourse("c-wed", "高等数学", dayOfWeek = 3)
        val normalSatCourse = baseCourse("c-sat", "周末选修", dayOfWeek = 6, startPeriod = 3, endPeriod = 4)

        val week5Cells =
            CourseExpander
                .occurrencesInWeek(sem, listOf(wedCourse, normalSatCourse), emptyList(), 5)
                .map { TimetableCell(it, CellKind.NORMAL) }
        val week4Cells =
            CourseExpander
                .occurrencesInWeek(sem, listOf(wedCourse, normalSatCourse), emptyList(), 4)
                .map { TimetableCell(it, CellKind.NORMAL) }

        assertTrue(resolveEffectiveShowWeekend(baseShowWeekend = false, cells = week5Cells))
        assertFalse(resolveEffectiveShowWeekend(baseShowWeekend = false, cells = week4Cells))
        assertTrue(resolveEffectiveShowWeekend(baseShowWeekend = true, cells = week4Cells))
        // Settings and semester override remain untouched.
        assertFalse(lightSettings.showWeekend)
        assertEquals(null, sem.showWeekendOverride)
    }

    @Test
    fun makeupWeekAutoExpandsShowsOverrideBadgesAndPreservesParcelClicks() {
        val wedWeek5 = LocalDate.of(2026, 10, 7)
        val thuWeek5 = LocalDate.of(2026, 10, 8)
        val satWeek5 = LocalDate.of(2026, 10, 10)
        val moveOv =
            DayScheduleOverride(
                id = "ov-move",
                mode = DayScheduleOverrideMode.MOVE,
                sourceDate = wedWeek5,
                targetDate = satWeek5,
                label = "国庆调休",
            )
        val cancelOv =
            DayScheduleOverride(
                id = "ov-cancel",
                mode = DayScheduleOverrideMode.CANCEL,
                sourceDate = thuWeek5,
                label = "校庆放假",
            )
        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = week1Monday,
                totalWeeks = 18,
                periods = GdutPeriods.default,
                dayOverrides = listOf(moveOv, cancelOv),
            )
        val cal = SemesterCalendar(sem)
        val wedCourse = baseCourse("c-wed", "高等数学", dayOfWeek = 3)
        val monCourse = baseCourse("c-mon", "线性代数", dayOfWeek = 1)
        val cells =
            CourseExpander
                .occurrencesInWeek(sem, listOf(monCourse, wedCourse), emptyList(), 5)
                .map { TimetableCell(it, CellKind.NORMAL) }

        val parcelTask =
            Task(
                id = "parcel-1",
                title = "菜鸟驿站 12-3-4567",
                due = wedWeek5.atTime(18, 0),
                dueHasTime = true,
                source = Source.PARCEL,
            )
        val blocks = listOf(BlockRow(parcelTask, color = 1, start = wedWeek5.atTime(18, 0), timed = false))

        val effectiveShowWeekend = resolveEffectiveShowWeekend(baseShowWeekend = false, cells = cells)
        assertTrue(effectiveShowWeekend)

        val clickedOverrides = mutableListOf<LocalDate>()
        val clickedParcels = mutableListOf<LocalDate>()

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                WeekGrid(
                    sem = sem,
                    cal = cal,
                    week = 5,
                    currentWeek = 5,
                    today = LocalDate.of(2026, 10, 5),
                    nowState = null,
                    cells = cells,
                    blocks = blocks,
                    defaultBlockMinutes = 45,
                    showTeacher = false,
                    gridWidth = 411.dp,
                    scroll = rememberScrollState(),
                    showWeekend = effectiveShowWeekend,
                    onParcelClick = { date, _ -> clickedParcels += date },
                    onDayOverrideClick = { date -> clickedOverrides += date },
                )
            }
        }
        rule.waitForIdle()

        // 7-day expanded header includes Saturday (10/10) and Sunday (10/11), plus moved class.
        rule.onNodeWithText("10/10").assertIsDisplayed()
        rule.onNodeWithText("10/11").assertIsDisplayed()
        rule.onNodeWithText("高等数学").assertIsDisplayed()

        // Override badges render on source (Wed "调", Thu "休") and target (Sat "补").
        rule.onNodeWithText(ctx.getString(R.string.day_override_header_moved_out_badge)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.day_override_header_cancel_badge)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.day_override_header_makeup_badge)).assertIsDisplayed()
        saveShot("week_grid_makeup_expanded.png")

        // Tapping parcel pill on Wednesday preserves parcel click behavior.
        rule.onNodeWithTag("week_header_parcel_$wedWeek5").performClick()
        rule.waitForIdle()
        assertEquals(listOf(wedWeek5), clickedParcels)

        // Tapping override headers opens DayOverrideSheet initialized to the tapped date.
        rule.onNodeWithTag("week_header_override_$wedWeek5").performClick()
        rule.onNodeWithTag("week_header_override_$satWeek5").performClick()
        rule.waitForIdle()
        assertEquals(listOf(wedWeek5, satWeek5), clickedOverrides)
    }

    @Test
    fun normalWeekWithoutWeekendOverridesStaysFiveColumns() {
        val wedWeek5 = LocalDate.of(2026, 10, 7)
        val satWeek5 = LocalDate.of(2026, 10, 10)
        val sem =
            Semester(
                id = "sem-1",
                name = "2026秋",
                week1Monday = week1Monday,
                totalWeeks = 18,
                periods = GdutPeriods.default,
                dayOverrides =
                    listOf(
                        DayScheduleOverride(
                            id = "ov-move",
                            mode = DayScheduleOverrideMode.MOVE,
                            sourceDate = wedWeek5,
                            targetDate = satWeek5,
                        ),
                    ),
            )
        val cal = SemesterCalendar(sem)
        val monCourse = baseCourse("c-mon", "线性代数", dayOfWeek = 1)
        val week4Cells =
            CourseExpander
                .occurrencesInWeek(sem, listOf(monCourse), emptyList(), 4)
                .map { TimetableCell(it, CellKind.NORMAL) }
        val effectiveShowWeekend = resolveEffectiveShowWeekend(baseShowWeekend = false, cells = week4Cells)
        assertFalse(effectiveShowWeekend)

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                WeekGrid(
                    sem = sem,
                    cal = cal,
                    week = 4,
                    currentWeek = 4,
                    today = LocalDate.of(2026, 9, 28),
                    nowState = null,
                    cells = week4Cells,
                    blocks = emptyList(),
                    defaultBlockMinutes = 45,
                    showTeacher = false,
                    gridWidth = 411.dp,
                    scroll = rememberScrollState(),
                    showWeekend = effectiveShowWeekend,
                )
            }
        }
        rule.waitForIdle()

        // Week 4 (Sep 28 - Oct 4): Friday is 10/2, Saturday 10/3 should be hidden.
        rule.onNodeWithText("10/2").assertIsDisplayed()
        assertTrue(rule.onAllNodes(hasText("10/3")).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodes(hasTestTag("week_header_override_$wedWeek5")).fetchSemanticsNodes().isEmpty())
    }

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, name)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.exists() && file.length() > 5_000L)
    }
}
