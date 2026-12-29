package app.goke.ui.screens

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.goke.R
import app.goke.SmokeTestApp
import app.goke.core.agenda.CellKind
import app.goke.core.agenda.TimetableCell
import app.goke.core.model.Course
import app.goke.core.model.CourseException
import app.goke.core.model.ExceptionType
import app.goke.core.model.GdutPeriods
import app.goke.core.model.Semester
import app.goke.core.model.Task
import app.goke.core.recurrence.CancelledCourseOccurrence
import app.goke.core.recurrence.CourseExpander
import app.goke.core.time.SemesterCalendar
import app.goke.data.DarkMode
import app.goke.data.Settings
import app.goke.data.ThemeSource
import app.goke.data.TimetableCardStyle
import app.goke.share.resolveBoxSelectedDays
import app.goke.share.resolveCourseDragTargetDay
import app.goke.share.resolveTimetableVisibleDays
import app.goke.ui.theme.GokeTheme
import app.goke.ui.weekdayShort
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = SmokeTestApp::class)
class WeekGridWeekStartTest {
    @get:Rule
    val rule = createComposeRule()

    private val ctx: Context
        get() = ApplicationProvider.getApplicationContext()

    private val week1Monday: LocalDate = LocalDate.of(2026, 9, 7)

    private val lightSettings =
        Settings(
            themeSource = ThemeSource.CUSTOM,
            seedColor = 0xFF2B6CB0.toInt(),
            darkMode = DarkMode.LIGHT,
            showWeekend = true,
            weekStartsMonday = false,
        )

    private fun testSemester(): Semester =
        Semester(
            id = "sem-week-start",
            name = "2026秋",
            week1Monday = week1Monday,
            totalWeeks = 18,
            periods = GdutPeriods.default,
        )

    private fun testCourse(
        id: String,
        name: String,
        dayOfWeek: Int,
        startPeriod: Int,
        endPeriod: Int,
        weeks: Set<Int> = setOf(1),
    ): Course =
        Course(
            id = id,
            semesterId = "sem-week-start",
            name = name,
            dayOfWeek = dayOfWeek,
            startPeriod = startPeriod,
            endPeriod = endPeriod,
            weeks = weeks,
            room = "教1-101",
        )

    @Test
    fun resolveTimetableVisibleDaysAndGestureHelpersHonorWeekStartAndWeekend() {
        assertEquals(listOf(1, 2, 3, 4, 5), resolveTimetableVisibleDays(showWeekend = false, weekStartsMonday = true))
        assertEquals(listOf(1, 2, 3, 4, 5), resolveTimetableVisibleDays(showWeekend = false, weekStartsMonday = false))
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), resolveTimetableVisibleDays(showWeekend = true, weekStartsMonday = true))
        assertEquals(listOf(7, 1, 2, 3, 4, 5, 6), resolveTimetableVisibleDays(showWeekend = true, weekStartsMonday = false))

        val sundayFirst = resolveTimetableVisibleDays(showWeekend = true, weekStartsMonday = false)
        assertEquals(listOf(7, 1), resolveBoxSelectedDays(sundayFirst, 0, 1))
        assertEquals(listOf(7, 1), resolveBoxSelectedDays(sundayFirst, 1, 0))
        assertEquals(listOf(7), resolveBoxSelectedDays(sundayFirst, 0, 0))

        // Dragging Monday (col 1) left 1 column lands on Sunday (dow 7).
        assertEquals(7, resolveCourseDragTargetDay(sundayFirst, origDow = 1, colDelta = -1))
        // Dragging Sunday (col 0) right 1 column lands on Monday (dow 1).
        assertEquals(1, resolveCourseDragTargetDay(sundayFirst, origDow = 7, colDelta = 1))
        // Dragging Sunday (col 0) left clamps to Sunday (dow 7).
        assertEquals(7, resolveCourseDragTargetDay(sundayFirst, origDow = 7, colDelta = -2))
        // Dragging Saturday (col 6) right clamps to Saturday (dow 6).
        assertEquals(6, resolveCourseDragTargetDay(sundayFirst, origDow = 6, colDelta = 3))

        val mondayFirst = resolveTimetableVisibleDays(showWeekend = true, weekStartsMonday = true)
        assertEquals(listOf(1, 2), resolveBoxSelectedDays(mondayFirst, 0, 1))
        assertEquals(7, resolveCourseDragTargetDay(mondayFirst, origDow = 6, colDelta = 1))
    }

    @Test
    fun sundayFirstOrdersHeadersCoursesTasksGhostsAndAfterHoursWithSundayInColumnZero() {
        val sem = testSemester()
        val cal = SemesterCalendar(sem)
        val sunCourse = testCourse("c-sun", "周日研讨", dayOfWeek = 7, startPeriod = 1, endPeriod = 2)
        val monCourse = testCourse("c-mon", "周一高数", dayOfWeek = 1, startPeriod = 1, endPeriod = 2)
        val otherWeekSunCourse = testCourse("c-other-sun", "非本周课", dayOfWeek = 7, startPeriod = 5, endPeriod = 6, weeks = setOf(2))
        val cancelledSunCourse = testCourse("c-cancel-sun", "停课实验", dayOfWeek = 7, startPeriod = 7, endPeriod = 8)

        val cells =
            CourseExpander
                .occurrencesInWeek(sem, listOf(sunCourse, monCourse), emptyList(), 1)
                .map { TimetableCell(it, CellKind.NORMAL) }

        val sunDate = cal.dateOf(1, 7) // 2026-09-13
        val monDate = cal.dateOf(1, 1) // 2026-09-07
        val sunTimedTask =
            Task(
                id = "t-sun-timed",
                title = "周日自习",
                blockStart = sunDate.atTime(10, 25),
                blockMinutes = 90,
            )
        val sunAfterHoursTask =
            Task(
                id = "t-sun-after",
                title = "周日晚训",
                blockStart = sunDate.atTime(22, 0),
                blockMinutes = 45,
            )
        val monAfterHoursTask =
            Task(
                id = "t-mon-after",
                title = "周一晚训",
                blockStart = monDate.atTime(22, 0),
                blockMinutes = 45,
            )
        val blocks =
            listOf(
                BlockRow(sunTimedTask, color = 1, start = sunTimedTask.blockStart!!, timed = true),
                BlockRow(sunAfterHoursTask, color = 2, start = sunAfterHoursTask.blockStart!!, timed = true),
                BlockRow(monAfterHoursTask, color = 3, start = monAfterHoursTask.blockStart!!, timed = true),
            )
        val cancelledItems =
            listOf(
                CancelledCourseOccurrence(
                    course = cancelledSunCourse,
                    exception =
                        CourseException(
                            id = "ex-cancel-sun",
                            courseId = cancelledSunCourse.id,
                            week = 1,
                            type = ExceptionType.CANCEL,
                        ),
                    week = 1,
                    date = sunDate,
                    startPeriod = 7,
                    endPeriod = 8,
                    start = sunDate.atTime(15, 25),
                    end = sunDate.atTime(17, 0),
                    room = cancelledSunCourse.room,
                ),
            )

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                WeekGrid(
                    sem = sem,
                    cal = cal,
                    week = 1,
                    currentWeek = 1,
                    today = sunDate,
                    nowState = null,
                    cells = cells,
                    blocks = blocks,
                    defaultBlockMinutes = 45,
                    showTeacher = false,
                    gridWidth = 411.dp,
                    scroll = rememberScrollState(),
                    showWeekend = true,
                    weekStartsMonday = false,
                    cardStyle = TimetableCardStyle.Default.copy(showOtherWeekCourses = true),
                    otherWeekCourses = listOf(otherWeekSunCourse),
                    cancelledItems = cancelledItems,
                )
            }
        }
        rule.waitForIdle()

        val sunHeaderLeft = rule.onNodeWithText("9/13").getUnclippedBoundsInRoot().left
        val monHeaderLeft = rule.onNodeWithText("9/7").getUnclippedBoundsInRoot().left
        val satHeaderLeft = rule.onNodeWithText("9/12").getUnclippedBoundsInRoot().left
        assertTrue("Expected Sunday (9/13) left of Monday (9/7)", sunHeaderLeft < monHeaderLeft)
        assertTrue("Expected Monday (9/7) left of Saturday (9/12)", monHeaderLeft < satHeaderLeft)

        val sunCourseLeft = rule.onNodeWithText("周日研讨").getUnclippedBoundsInRoot().left
        val monCourseLeft = rule.onNodeWithText("周一高数").getUnclippedBoundsInRoot().left
        assertTrue("Expected Sunday course left of Monday course", sunCourseLeft < monCourseLeft)

        val sunTaskLeft = rule.onNodeWithText("周日自习").getUnclippedBoundsInRoot().left
        assertTrue("Expected Sunday timed task in Sunday column", sunTaskLeft < monCourseLeft)

        val otherPrefix = ctx.getString(R.string.timetable_other_week_prefix)
        val otherGhostLeft = rule.onNodeWithText("${otherPrefix}非本周课").getUnclippedBoundsInRoot().left
        assertTrue("Expected Sunday other-week ghost card in Sunday column", otherGhostLeft < monCourseLeft)

        val cancelledGhostLeft = rule.onNodeWithText("停课实验").getUnclippedBoundsInRoot().left
        assertTrue("Expected Sunday cancelled ghost card in Sunday column", cancelledGhostLeft < monCourseLeft)

        val sunAfterLeft = rule.onNodeWithText("周日晚训").getUnclippedBoundsInRoot().left
        val monAfterLeft = rule.onNodeWithText("周一晚训").getUnclippedBoundsInRoot().left
        assertTrue("Expected Sunday after-hours item left of Monday after-hours item", sunAfterLeft < monAfterLeft)

        saveShot("week_grid_sunday_first.png")
    }

    @Test
    fun sundayFirstEmptySlotTapBoxSelectAndCourseDragResolveExactWeekdays() {
        val sem = testSemester()
        val cal = SemesterCalendar(sem)
        val monCourse = testCourse("c-mon", "周一高数", dayOfWeek = 1, startPeriod = 1, endPeriod = 2)
        val cells =
            CourseExpander
                .occurrencesInWeek(sem, listOf(monCourse), emptyList(), 1)
                .map { TimetableCell(it, CellKind.NORMAL) }

        val emptyTaps = mutableListOf<Pair<Int, Int>>()
        val boxSelections = mutableListOf<Triple<List<Int>, Int, Int>>()
        val courseMoves = mutableListOf<Triple<Int, Int, Int>>()

        rule.setContent {
            GokeTheme(settings = lightSettings) {
                WeekGrid(
                    sem = sem,
                    cal = cal,
                    week = 1,
                    currentWeek = 1,
                    today = cal.dateOf(1, 1),
                    nowState = null,
                    cells = cells,
                    blocks = emptyList(),
                    defaultBlockMinutes = 45,
                    showTeacher = false,
                    gridWidth = 411.dp,
                    scroll = rememberScrollState(),
                    showWeekend = true,
                    weekStartsMonday = false,
                    onEmptySlotClick = { dow, period -> emptyTaps += dow to period },
                    onBoxSelect = { days, startP, endP -> boxSelections += Triple(days, startP, endP) },
                    onMoveCourse = { _, targetDow, targetStart, targetEnd ->
                        courseMoves += Triple(targetDow, targetStart, targetEnd)
                    },
                )
            }
        }
        rule.waitForIdle()

        val sunHeaderBounds = rule.onNodeWithText("9/13").getUnclippedBoundsInRoot()
        val monHeaderBounds = rule.onNodeWithText("9/7").getUnclippedBoundsInRoot()
        val colWidthPx =
            with(rule.density) {
                (monHeaderBounds.left - sunHeaderBounds.left).toPx()
            }
        val sunCenterX = with(rule.density) { ((sunHeaderBounds.left + sunHeaderBounds.right) / 2f).toPx() }
        val monCenterX = with(rule.density) { ((monHeaderBounds.left + monHeaderBounds.right) / 2f).toPx() }
        val period3Y = with(rule.density) { (sunHeaderBounds.bottom + 140.dp).toPx() }

        // 1. Tap empty slot in column 0 (Sunday) and column 1 (Monday).
        rule.onRoot().performTouchInput {
            click(Offset(sunCenterX, period3Y))
        }
        rule.onRoot().performTouchInput {
            click(Offset(monCenterX, period3Y))
        }
        rule.waitForIdle()
        assertEquals(2, emptyTaps.size)
        assertEquals(7, emptyTaps[0].first)
        assertEquals(1, emptyTaps[1].first)

        // 2. Long-press box-select across column 0 (Sunday) and column 1 (Monday).
        rule.onRoot().performTouchInput {
            down(Offset(sunCenterX, period3Y))
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100L)
            moveTo(Offset(monCenterX, period3Y))
            up()
        }
        rule.waitForIdle()
        assertEquals(1, boxSelections.size)
        assertEquals(listOf(7, 1), boxSelections[0].first)

        // 3. Long-press drag Monday course 1 column left onto Sunday (column 0).
        rule.onNodeWithText("周一高数").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100L)
            moveBy(Offset(-colWidthPx, 0f))
            up()
        }
        rule.waitForIdle()
        assertEquals(1, courseMoves.size)
        assertEquals(7, courseMoves[0].first)
        assertEquals(1, courseMoves[0].second)
        assertEquals(2, courseMoves[0].third)
    }

    @Test
    fun hiddenWeekendsStayFiveDayAndQuickSettingsExplainsMondayStartRestriction() {
        val sem = testSemester()
        val cal = SemesterCalendar(sem)

        rule.setContent {
            GokeTheme(settings = lightSettings.copy(showWeekend = false, weekStartsMonday = false)) {
                WeekGrid(
                    sem = sem,
                    cal = cal,
                    week = 1,
                    currentWeek = 1,
                    today = cal.dateOf(1, 1),
                    nowState = null,
                    cells = emptyList(),
                    blocks = emptyList(),
                    defaultBlockMinutes = 45,
                    showTeacher = false,
                    gridWidth = 411.dp,
                    scroll = rememberScrollState(),
                    showWeekend = false,
                    weekStartsMonday = false,
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.weekdayShort(1)).assertIsDisplayed()
        rule.onNodeWithText(ctx.weekdayShort(5)).assertIsDisplayed()
        assertTrue(rule.onAllNodes(hasText(ctx.weekdayShort(6))).fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodes(hasText(ctx.weekdayShort(7))).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun quickSettingsDisablesAndExplainsMondayStartWhenWeekendsHidden() {
        val weekStartToggles = mutableListOf<Boolean>()
        rule.setContent {
            GokeTheme(settings = Settings(showWeekend = false, weekStartsMonday = false)) {
                TimetableQuickSettingsSheet(
                    visible = true,
                    settings = Settings(showWeekend = false, weekStartsMonday = false),
                    weekendOverride = null,
                    onToggleWeekend = {},
                    onResetWeekendOverride = {},
                    onToggleTeacher = {},
                    onToggleWeekStartsMonday = { weekStartToggles += it },
                    onOpenStyle = {},
                    onOpenPeriods = {},
                    onOpenEditTimetable = {},
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()

        rule.onNodeWithText(ctx.getString(R.string.timetable_week_starts_monday)).assertIsDisplayed()
        rule.onNodeWithText(ctx.getString(R.string.timetable_week_starts_monday_weekend_hidden_hint)).assertIsDisplayed()

        val switches = rule.onAllNodes(isToggleable())
        // 0: showWeekend, 1: showTeacher, 2: weekStartsMonday
        switches[2].assertIsNotEnabled()
        assertTrue(weekStartToggles.isEmpty())
    }

    @Test
    fun quickSettingsEnablesMondayStartWhenWeekendsVisible() {
        val weekStartToggles = mutableListOf<Boolean>()
        rule.setContent {
            GokeTheme(settings = Settings(showWeekend = true, weekStartsMonday = true)) {
                TimetableQuickSettingsSheet(
                    visible = true,
                    settings = Settings(showWeekend = true, weekStartsMonday = true),
                    weekendOverride = null,
                    onToggleWeekend = {},
                    onResetWeekendOverride = {},
                    onToggleTeacher = {},
                    onToggleWeekStartsMonday = { weekStartToggles += it },
                    onOpenStyle = {},
                    onOpenPeriods = {},
                    onOpenEditTimetable = {},
                    onDismiss = {},
                )
            }
        }
        rule.waitForIdle()

        rule.onAllNodesWithText(ctx.getString(R.string.timetable_week_starts_monday_weekend_hidden_hint)).assertCountEquals(0)
        val switches = rule.onAllNodes(isToggleable())
        switches[2].assertIsEnabled()
        switches[2].performClick()
        rule.waitForIdle()
        assertEquals(listOf(false), weekStartToggles)
    }

    private fun saveShot(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File("build/shots").apply { mkdirs() }
        val file = File(dir, name)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(file.exists() && file.length() > 5_000L)
    }
}
